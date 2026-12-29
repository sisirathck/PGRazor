package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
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
import android.widget.Switch;
import android.widget.TextView;
import android.widget.Toast;

import static dev.pgrazor.AutomationManagerPreferences.Setting.*;

/**
 * Full-screen Automation Manager styled with the dev branch's 3-tier AutomationDesign surfaces,
 * exposing only dev2's features: Global Setup (Catching, Walking, Auto-tag) and Activities (Auto-walk).
 */
final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    static void show(Activity activity) {
        if (activity.isFinishing() || activity.isDestroyed()) return;
        Context ui = Theme.wrap(activity);
        Dialog dialog = new Dialog(ui, android.R.style.Theme_DeviceDefault_NoActionBar_Fullscreen);
        dialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        LinearLayout root = column(ui);
        root.setBackgroundColor(AutomationDesign.tier0Canvas());

        ScrollView scroll = new ScrollView(ui);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

        int gutter = AutomationDesign.dp(ui, SettingsUi.gutter(ui));
        LinearLayout body = column(ui);
        body.setPadding(gutter, AutomationDesign.dp(ui, 12), gutter, AutomationDesign.dp(ui, 16));
        scroll.addView(body);

        // ── Header ──
        LinearLayout header = row(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout titles = column(ui);
        TextView eyebrow = AutomationDesign.eyebrow(ui, "AUTOMATION");
        titles.addView(eyebrow);
        TextView title = SettingsUi.title(ui, "Automation Manager");
        title.setAccessibilityHeading(true);
        title.setTextColor(AutomationDesign.textPrimary());
        titles.addView(title);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView statePill = AutomationDesign.mutedPill(ui, "Idle");
        header.addView(statePill, new LinearLayout.LayoutParams(-2, -2));
        LinearLayout.LayoutParams headerLp = new LinearLayout.LayoutParams(-1, -2);
        headerLp.bottomMargin = AutomationDesign.dp(ui, 12);
        body.addView(header, headerLp);

        // ── Run control card (Tier 1) ──
        LinearLayout runCard = tier1Card(ui);
        TextView walkStatus = new TextView(ui);
        walkStatus.setTextSize(12f);
        walkStatus.setTextColor(AutomationDesign.textMuted());
        walkStatus.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        walkStatus.setPadding(0, 0, 0, AutomationDesign.dp(ui, 10));
        runCard.addView(walkStatus);

        LinearLayout controls = row(ui);
        Button primaryBtn = styledButton(ui, "Start", false);
        Button stopBtn = styledButton(ui, "Stop", true);
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(0, -2, 1f);
        controls.addView(primaryBtn, playLp);
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(0, -2, 1f);
        stopLp.leftMargin = AutomationDesign.dp(ui, 8);
        controls.addView(stopBtn, stopLp);
        runCard.addView(controls);
        body.addView(runCard, cardMargins(ui));

        // ── Refresh hooks ──
        final Runnable[] autoTagRefresh = new Runnable[1];
        final Runnable[] multiRefresh = new Runnable[1];
        Runnable updateRun = () -> {
            boolean multiRunning = AutomationManagerMultiAccount.running();
            boolean active = AutomationManager.active() || multiRunning;
            boolean paused = AutomationManager.paused();
            if (!active) {
                AutomationDesign.stylePill(ui, statePill, AutomationDesign.textMuted(),
                    AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke());
                statePill.setText("Idle");
                primaryBtn.setText("Start");
                primaryBtn.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, false)));
                stopBtn.setVisibility(View.GONE);
            } else if (paused) {
                AutomationDesign.stylePill(ui, statePill, AutomationDesign.amber(),
                    AutomationDesign.amberSoft(), AutomationDesign.amberStroke());
                statePill.setText("Paused");
                primaryBtn.setText("Resume");
                primaryBtn.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, false)));
                stopBtn.setVisibility(View.VISIBLE);
            } else {
                AutomationDesign.stylePill(ui, statePill, AutomationDesign.success(),
                    AutomationDesign.successSoft(), AutomationDesign.successStroke());
                statePill.setText(multiRunning ? "Rotating" : "Running");
                primaryBtn.setText(AutomationManager.active() ? "Pause" : "Switching…");
                primaryBtn.setBackground(SettingsUi.ripple(SettingsUi.rounded(ui,
                    AutomationDesign.dark() ? 0xffb45309 : 0xffd97706, 10)));
                stopBtn.setVisibility(View.VISIBLE);
            }
            String multi = multiRunning ? AutomationManagerMultiAccount.statusText() : "";
            String walk = AutomationManager.active() ? AutoWalkDynamic.managedStatus() : "";
            String status = !active ? "Ready to run Catching, Auto-tag and optional Auto-walk."
                : (paused ? "Paused — tap Resume to continue."
                    : (!multi.isEmpty() ? multi : (walk.isEmpty() ? "Catching active." : walk)));
            if (!status.contentEquals(walkStatus.getText())) walkStatus.setText(status);
            if (autoTagRefresh[0] != null) autoTagRefresh[0].run();
            if (multiRefresh[0] != null) multiRefresh[0].run();
        };

        primaryBtn.setOnClickListener(view -> {
            if (!AutomationManager.active() && !AutomationManagerMultiAccount.running()) {
                String error = Control.startAutomationManager();
                if (error != null) Toast.makeText(ui, error, Toast.LENGTH_SHORT).show();
            } else if (AutomationManager.active() && AutomationManager.paused()) {
                Control.resumeAutomationManager();
            } else if (AutomationManager.active()) {
                Control.pauseAutomationManager();
            }
            updateRun.run();
        });
        stopBtn.setOnClickListener(view -> {
            Control.stopAutomationManager();
            updateRun.run();
        });

        // ── Global Setup (Tier 1 card with Tier 2 disclosure cards) ──
        TextView globalLabel = AutomationDesign.eyebrow(ui, "GLOBAL SETUP");
        globalLabel.setPadding(0, AutomationDesign.dp(ui, 8), 0, AutomationDesign.dp(ui, 6));
        body.addView(globalLabel);

        LinearLayout globalCard = tier1Card(ui);
        TextView catchSummary = AutomationDesign.mutedPill(ui, "");
        LinearLayout catchBody = disclosure(ui, globalCard, AutomationDesign.SectionIcon.KIND_CATCH,
            "Catching", catchSummary, false);
        buildCatching(activity, ui, catchBody, catchSummary);

        TextView spinSummary = AutomationDesign.mutedPill(ui, "");
        LinearLayout spinBody = disclosure(ui, globalCard, AutomationDesign.SectionIcon.KIND_BAG,
            "PokéStops", spinSummary, false);
        buildPokestops(ui, spinBody, spinSummary);

        TextView walkSummary = AutomationDesign.mutedPill(ui, "");
        LinearLayout walkBody = disclosure(ui, globalCard, AutomationDesign.SectionIcon.KIND_WALK,
            "Walking", walkSummary, false);
        buildWalking(ui, walkBody, walkSummary);

        TextView tagSummary = AutomationDesign.mutedPill(ui, "");
        LinearLayout tagBody = disclosure(ui, globalCard, AutomationDesign.SectionIcon.KIND_LINKS,
            "Auto-tag", tagSummary, true);
        autoTagRefresh[0] = buildAutoTagSection(activity, ui, tagBody, tagSummary, autoTagRefresh);

        LinearLayout itemsCard = column(ui);
        itemsCard.setBackground(AutomationDesign.tier2Background(ui));
        final TextView[] itemsVal = new TextView[1];
        AutomationDesign.subRow(ui, itemsCard, "Smart item transfer", itemsVal, false, true, view ->
            SmartItemsDialog.show(activity, ui, () -> itemsVal[0].setText(
                Control.itemTransferEnabled() ? (Control.managingItems() ? "Smart" : "Manual") : "Off")));
        itemsVal[0].setText(Control.itemTransferEnabled() ? (Control.managingItems() ? "Smart" : "Manual") : "Off");
        globalCard.addView(itemsCard);
        body.addView(globalCard, cardMargins(ui));

        // ── Activities (Tier 1 card) ──
        TextView activitiesLabel = AutomationDesign.eyebrow(ui, "ACTIVITIES");
        activitiesLabel.setPadding(0, AutomationDesign.dp(ui, 8), 0, AutomationDesign.dp(ui, 6));
        body.addView(activitiesLabel);

        LinearLayout activitiesCard = tier1Card(ui);
        activitiesCard.setPadding(0, 0, 0, 0);
        final TextView[] walkVal = new TextView[1];
        AutomationDesign.subRow(ui, activitiesCard, "Auto-walk", walkVal, false, true, view ->
            editAutoWalk(activity, () -> walkVal[0].setText(autoWalkValue())));
        walkVal[0].setText(autoWalkValue());
        body.addView(activitiesCard, cardMargins(ui));

        // ── Multi-account (Tier 1 card with Tier 2 disclosure) ──
        TextView multiLabel = AutomationDesign.eyebrow(ui, "MULTI-ACCOUNT");
        multiLabel.setPadding(0, AutomationDesign.dp(ui, 8), 0, AutomationDesign.dp(ui, 6));
        body.addView(multiLabel);

        LinearLayout multiCard = tier1Card(ui);
        TextView multiSummary = AutomationDesign.mutedPill(ui, "");
        LinearLayout multiBody = disclosure(ui, multiCard, AutomationDesign.SectionIcon.KIND_LINKS,
            "Auto account switch", multiSummary, false);
        multiRefresh[0] = buildMultiAccountSection(activity, ui, multiBody, multiSummary, multiRefresh);
        body.addView(multiCard, cardMargins(ui));

        // ── Footer ──
        root.addView(AutomationDesign.divider(ui), new LinearLayout.LayoutParams(-1, AutomationDesign.dp(ui, 1)));
        LinearLayout footer = column(ui);
        footer.setBackgroundColor(AutomationDesign.tier1Card());
        footer.setPadding(gutter, AutomationDesign.dp(ui, 10), gutter, AutomationDesign.dp(ui, 10));
        Button done = styledButton(ui, "Done", false);
        done.setOnClickListener(view -> dialog.dismiss());
        footer.addView(done);
        root.addView(footer);
        dialog.setContentView(root);

        Handler handler = new Handler(Looper.getMainLooper());
        Runnable refresh = new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                updateRun.run();
                handler.postDelayed(this, 500);
            }
        };
        DialogLifecycle.bind(activity, dialog, () -> handler.removeCallbacks(refresh));
        dialog.setOnShowListener(ignored -> {
            Window window = dialog.getWindow();
            if (window != null) {
                window.setLayout(-1, -1);
                window.addFlags(WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS
                    | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN);
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setBackgroundDrawable(new ColorDrawable(AutomationDesign.tier0Canvas()));
                window.setStatusBarColor(AutomationDesign.tier0Canvas());
                window.setNavigationBarColor(AutomationDesign.tier1Card());
                if (Build.VERSION.SDK_INT >= 28) {
                    WindowManager.LayoutParams lp = window.getAttributes();
                    lp.layoutInDisplayCutoutMode =
                        WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
                    window.setAttributes(lp);
                }
                SettingsUi.systemBars(window, !Theme.dark());
            }
            refresh.run();
        });
        dialog.show();
    }

    private static String autoWalkValue() {
        return AutomationManager.get(AUTO_WALK) == 0
            ? "Off" : AutomationManager.get(AUTO_WALK_POIS) + " POIs";
    }

    private static void editAutoWalk(Activity activity, Runnable saved) {
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int pad = AutomationDesign.dp(ui, 16);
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

    private static void buildCatching(Activity activity, Context ui, LinearLayout body, TextView pill) {
        final TextView[] modeVal = new TextView[1];
        final TextView[] speedVal = new TextView[1];
        LinearLayout radius = column(ui);
        Runnable refreshRadius = slider(radius, "Batch Catch radius", BATCH_RADIUS, " m", () -> updateCatchPill(pill));
        body.addView(radius);

        LinearLayout speedRow = AutomationDesign.subRow(ui, body, "Catch speed", speedVal, true, false, view ->
            Theme.builder(ui).setTitle("Catch speed")
                .setSingleChoiceItems(SmartCatchSettings.SPEED_NAMES, smartSpeedIndex(), (dialog, choice) -> {
                    AutomationManager.set(SMART_SPEED, SmartCatchSettings.SPEED_VALUES[choice]);
                    speedVal[0].setText(SmartCatchSettings.SPEED_NAMES[smartSpeedIndex()]);
                    updateCatchPill(pill);
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show());
        speedVal[0].setText(SmartCatchSettings.SPEED_NAMES[smartSpeedIndex()]);

        String[] modes = {"Batch Catch", "Smart Catch"};
        Runnable updateMode = () -> {
            boolean batch = AutomationManager.get(BATCH_CATCH) != 0;
            modeVal[0].setText(modes[batch ? 0 : 1]);
            radius.setVisibility(batch ? View.VISIBLE : View.GONE);
            speedRow.setVisibility(batch ? View.GONE : View.VISIBLE);
            refreshRadius.run();
            updateCatchPill(pill);
        };
        LinearLayout modeRow = AutomationDesign.subRow(ui, body, "Catch mode", modeVal, true, false, view ->
            Theme.builder(ui).setTitle("Catch mode")
                .setSingleChoiceItems(modes, AutomationManager.get(BATCH_CATCH) != 0 ? 0 : 1, (dialog, choice) -> {
                    AutomationManager.set(BATCH_CATCH, choice == 0 ? 1 : 0);
                    updateMode.run();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show());
        body.removeView(modeRow);
        body.addView(modeRow, 0);
        updateMode.run();

        CheckBox spawn = checkBox(body, "Spawn Booster");
        spawn.setChecked(Control.spawnBooster());
        spawn.setOnCheckedChangeListener((box, checked) -> Control.setSpawnBooster(checked));

        CheckBox prioritize = checkBox(body, "Prioritize catching Pokémon when bag is full");
        LinearLayout prioPanel = column(ui);
        slider(prioPanel, "Stop spinning at bag fullness", PRIORITIZE_CATCH_BAG_PCT, "%", () -> {});
        final TextView[] reserveVal = new TextView[1];
        Runnable updateReserve = () -> {
            String text = AutomationManager.get(PRIORITIZE_CATCH_RES_POKE) + " / "
                + AutomationManager.get(PRIORITIZE_CATCH_RES_GREAT) + " / "
                + AutomationManager.get(PRIORITIZE_CATCH_RES_ULTRA);
            if (!text.contentEquals(reserveVal[0].getText())) reserveVal[0].setText(text);
        };
        AutomationDesign.subRow(ui, prioPanel, "Resume spin ball reserve (P/G/U)", reserveVal, false, true, v ->
            editBallReserve(activity, ui, updateReserve));
        updateReserve.run();
        TextView prioStatus = SettingsUi.caption(ui, "");
        prioStatus.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 4),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 8));
        String status = AutomationManager.prioritizeCatchStatus();
        prioStatus.setText(status.isEmpty() ? "Pause spinning until balls drop to reserve." : status);
        prioPanel.addView(prioStatus);
        body.addView(prioPanel);

        Runnable refreshPrio = () -> {
            boolean on = AutomationManager.get(PRIORITIZE_CATCH) != 0;
            prioPanel.setVisibility(on ? View.VISIBLE : View.GONE);
            String st = AutomationManager.prioritizeCatchStatus();
            prioStatus.setText(st.isEmpty() ? "Pause spinning until balls drop to reserve." : st);
        };
        prioritize.setChecked(AutomationManager.get(PRIORITIZE_CATCH) != 0);
        prioritize.setOnCheckedChangeListener((box, checked) -> {
            AutomationManager.set(PRIORITIZE_CATCH, checked ? 1 : 0);
            refreshPrio.run();
        });
        refreshPrio.run();
    }

    private static void editBallReserve(Activity activity, Context ui, Runnable onSave) {
        LinearLayout box = column(ui);
        int pad = AutomationDesign.dp(ui, 16);
        box.setPadding(pad, 0, pad, pad);
        EditText poke = reserveInput(ui, box, "Poké Ball reserve", AutomationManager.get(PRIORITIZE_CATCH_RES_POKE));
        EditText great = reserveInput(ui, box, "Great Ball reserve", AutomationManager.get(PRIORITIZE_CATCH_RES_GREAT));
        EditText ultra = reserveInput(ui, box, "Ultra Ball reserve", AutomationManager.get(PRIORITIZE_CATCH_RES_ULTRA));
        AlertDialog dialog = Theme.builder(ui).setTitle("Ball reserve to resume spinning")
            .setMessage("Stay catch-only until all three ball counts are at or below these reserves.")
            .setView(box).setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> {
            Theme.style(box);
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
                int p, g, u;
                try {
                    p = Integer.parseInt(poke.getText().toString().trim());
                    g = Integer.parseInt(great.getText().toString().trim());
                    u = Integer.parseInt(ultra.getText().toString().trim());
                } catch (NumberFormatException invalid) {
                    poke.setError("Enter 0–9999");
                    return;
                }
                if (!PRIORITIZE_CATCH_RES_POKE.valid(p) || !PRIORITIZE_CATCH_RES_GREAT.valid(g)
                        || !PRIORITIZE_CATCH_RES_ULTRA.valid(u)) {
                    poke.setError("Enter 0–9999");
                    return;
                }
                AutomationManager.set(PRIORITIZE_CATCH_RES_POKE, p);
                AutomationManager.set(PRIORITIZE_CATCH_RES_GREAT, g);
                AutomationManager.set(PRIORITIZE_CATCH_RES_ULTRA, u);
                onSave.run();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static EditText reserveInput(Context ui, LinearLayout parent, String label, int value) {
        TextView tv = new TextView(ui);
        tv.setText(label);
        parent.addView(tv);
        EditText et = new EditText(ui);
        et.setInputType(InputType.TYPE_CLASS_NUMBER);
        et.setSingleLine(true);
        et.setText(Integer.toString(value));
        parent.addView(et);
        return et;
    }

    private static void updateCatchPill(TextView pill) {
        boolean batch = AutomationManager.get(BATCH_CATCH) != 0;
        String text = batch ? (AutomationManager.get(BATCH_RADIUS) + " m")
            : SmartCatchSettings.SPEED_NAMES[smartSpeedIndex()];
        if (!text.contentEquals(pill.getText())) pill.setText(text);
    }

    private static int smartSpeedIndex() {
        int speed = AutomationManager.get(SMART_SPEED);
        return SmartCatchSettings.speedIndex(speed < 0 ? SmartCatchSettings.speed() : speed);
    }

    private static void buildPokestops(Context ui, LinearLayout body, TextView pill) {
        LinearLayout range = column(ui);
        Runnable update = () -> {
            boolean batch = AutomationManager.get(SPIN_BATCH) != 0;
            range.setVisibility(batch ? View.VISIBLE : View.GONE);
            pill.setText(batch ? AutomationManager.get(SPIN_MIN) + "–" + AutomationManager.get(SPIN_MAX) + " m" : "One-by-one");
        };
        TextView[] mode = new TextView[1];
        String[] modes = {"One-by-one", "Batch (Area Spin)"};
        AutomationDesign.subRow(ui, body, "Spin mode", mode, true, false, view ->
            Theme.builder(ui).setTitle("Spin mode")
                .setSingleChoiceItems(modes, AutomationManager.get(SPIN_BATCH) != 0 ? 1 : 0, (dialog, choice) -> {
                    AutomationManager.set(SPIN_BATCH, choice == 1 ? 1 : 0);
                    mode[0].setText(modes[choice]);
                    update.run();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).show());
        mode[0].setText(modes[AutomationManager.get(SPIN_BATCH)]);
        slider(body, "Spins per session", SPIN_LIMIT, "", update);
        body.addView(range);
        Runnable[] refresh = new Runnable[2];
        refresh[0] = slider(range, "Minimum batch radius", SPIN_MIN, " m", () -> {
            refresh[1].run(); update.run();
        });
        refresh[1] = slider(range, "Maximum batch radius", SPIN_MAX, " m", () -> {
            refresh[0].run(); update.run();
        });
        update.run();
    }

    private static void buildWalking(Context ui, LinearLayout body, TextView pill) {
        TextView help = SettingsUi.caption(ui, "Applies to Auto-walk while Automation Manager is running.");
        help.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 8), AutomationDesign.dp(ui, 12), 0);
        body.addView(help);

        CheckBox randomize = checkBox(body, "Randomize walking speed");

        LinearLayout fixed = column(ui);
        slider(fixed, "Walking speed", WALK_SPEED, " km/h", () -> updateWalkPill(pill));
        body.addView(fixed);
        LinearLayout range = column(ui);
        Runnable[] update = new Runnable[2];
        update[0] = slider(range, "Minimum speed", WALK_MIN, " km/h", () -> {
            update[1].run();
            updateWalkPill(pill);
        });
        update[1] = slider(range, "Maximum speed", WALK_MAX, " km/h", () -> {
            update[0].run();
            updateWalkPill(pill);
        });
        slider(range, "Change speed every", WALK_INTERVAL, " s", () -> {});
        body.addView(range);

        Runnable refresh = () -> {
            boolean random = AutomationManager.get(RANDOMIZE_SPEED) != 0;
            fixed.setVisibility(random ? View.GONE : View.VISIBLE);
            range.setVisibility(random ? View.VISIBLE : View.GONE);
            updateWalkPill(pill);
        };
        randomize.setChecked(AutomationManager.get(RANDOMIZE_SPEED) != 0);
        randomize.setOnCheckedChangeListener((box, checked) -> {
            AutomationManager.set(RANDOMIZE_SPEED, checked ? 1 : 0);
            refresh.run();
        });
        refresh.run();
    }

    private static void updateWalkPill(TextView pill) {
        String text = AutomationManager.get(RANDOMIZE_SPEED) != 0
            ? (AutomationManager.get(WALK_MIN) + "–" + AutomationManager.get(WALK_MAX) + " km/h")
            : (AutomationManager.get(WALK_SPEED) + " km/h");
        if (!text.contentEquals(pill.getText())) pill.setText(text);
    }

    private static Runnable buildAutoTagSection(Activity activity, Context ui,
            LinearLayout container, TextView summaryPill, Runnable[] refreshRef) {
        final boolean[] syncing = {false};

        Switch enableSwitch = new Switch(ui);
        enableSwitch.setText("Auto-tag kept catches");
        enableSwitch.setTextSize(13f);
        enableSwitch.setTextColor(AutomationDesign.textPrimary());
        enableSwitch.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 8),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 4));
        container.addView(enableSwitch);

        AutoTagPreferences tags = AutomationManager.autoTag;
        CheckBox create = checkBox(container, "Create tag if it doesn't exist");
        create.setOnCheckedChangeListener((v, checked) -> {
            if (syncing[0]) return;
            tags.create = checked;
            Control.saveSettings();
        });

        final TextView[] editVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Edit tag names", editVal, false, true, v -> {
            String[] labels = AutoTagPreferences.TAGS.clone();
            for (int i = 0; i < labels.length; i++) {
                String name = tags.label(labels[i]);
                if (!name.equals(labels[i])) labels[i] += " → " + name;
            }
            AlertDialog picker = Theme.builder(ui).setTitle("Tag names").setItems(labels, (dialog, index) -> {
                String key = AutoTagPreferences.TAGS[index];
                EditText input = new EditText(ui);
                input.setSingleLine(true);
                input.setText(tags.label(key));
                AlertDialog editor = Theme.builder(ui).setTitle(key)
                    .setMessage("Used for future matches. Clear to restore the default. Level and league names keep their thresholds.")
                    .setView(input).setNegativeButton("Cancel", null).setPositiveButton("Save", null).show();
                Theme.chrome(editor);
                editor.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(save -> {
                    String name = input.getText().toString().trim();
                    if (!AutoTagPreferences.validName(name)) {
                        input.setError("Use up to 24 characters without |");
                        return;
                    }
                    tags.rename(key, name);
                    Control.saveSettings();
                    editor.dismiss();
                });
            }).show();
            Theme.chrome(picker);
        });
        editVal[0].setText(AutoTagPreferences.TAGS.length + " tags");

        final TextView[] scanVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Tag existing Pokémon", scanVal, false, true, v -> {
            if (tags.scan != 0) {
                tags.scan = 0;
                tags.setStatus("Storage scan cancelled");
                if (refreshRef[0] != null) refreshRef[0].run();
                return;
            }
            AlertDialog confirm = Theme.builder(ui).setTitle("Tag existing Pokémon?")
                .setMessage("Apply selected rules to storage once, adding missing tags and removing stale tags for enabled rules. Custom tags and country rules are kept.")
                .setNegativeButton("Cancel", null).setPositiveButton("Start", (dialog, which) -> {
                    tags.scan = SystemClock.elapsedRealtime();
                    tags.setStatus("Starting storage scan…");
                    if (refreshRef[0] != null) refreshRef[0].run();
                }).show();
            Theme.chrome(confirm);
        });

        CheckBox locationCheck = checkBox(container, "Tag by location (country)");
        locationCheck.setOnCheckedChangeListener((v, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAutoTagRuleEnabled(AutoTagPreferences.RULE_LOCATION, checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });

        final TextView[] rulesVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Tag rules", rulesVal, false, true, v -> {
            int current = AutomationManager.autoTagMask();
            boolean[] checked = new boolean[AutoTagPreferences.RULE_FLAGS.length];
            for (int i = 0; i < checked.length; i++) {
                checked[i] = (current & AutoTagPreferences.RULE_FLAGS[i]) != 0;
            }
            AlertDialog dlg = Theme.builder(ui)
                .setTitle("Auto-tag rules")
                .setMultiChoiceItems(AutoTagPreferences.RULE_LABELS, checked,
                    (d, which, isChecked) -> checked[which] = isChecked)
                .setNeutralButton("Select all", (d, w) -> {
                    AutomationManager.setAutoTagMask(AutoTagPreferences.RULE_ALL);
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", (d, w) -> {
                    int next = 0;
                    for (int i = 0; i < checked.length; i++) {
                        if (checked[i]) next |= AutoTagPreferences.RULE_FLAGS[i];
                    }
                    AutomationManager.setAutoTagMask(next);
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .create();
            DialogLifecycle.bind(activity, dlg, null);
            dlg.show();
            Theme.chrome(dlg);
        });

        final TextView[] gymCpVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Gym min CP", gymCpVal, false, true, v ->
            promptBoundedNumber(activity, ui, "Gym minimum CP",
                "Tag kept Pokémon at or above this CP with Gym (" + AutoTagPreferences.MIN_GYM_CP
                    + "–" + AutoTagPreferences.MAX_GYM_CP + ").",
                AutomationManager.autoTagGymMinCp(),
                AutoTagPreferences.MIN_GYM_CP, AutoTagPreferences.MAX_GYM_CP, n -> {
                    AutomationManager.setAutoTagGymMinCp(n);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }));

        TextView statusTv = new TextView(ui);
        statusTv.setTextSize(11.5f);
        statusTv.setTextColor(AutomationDesign.textMuted());
        statusTv.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 6),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 10));
        container.addView(statusTv);

        enableSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAutoTagEnabled(checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });

        Runnable refresh = () -> {
            syncing[0] = true;
            try {
                boolean enabled = AutomationManager.autoTagEnabled();
                if (enableSwitch.isChecked() != enabled) enableSwitch.setChecked(enabled);
                if (create.isChecked() != tags.create) create.setChecked(tags.create);
                boolean locOn = AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_LOCATION);
                if (locationCheck.isChecked() != locOn) locationCheck.setChecked(locOn);
                String summary = enabled
                    ? (AutomationManager.autoTagRuleCount() + "/" + AutoTagPreferences.RULE_FLAGS.length)
                    : "Off";
                if (!summary.contentEquals(summaryPill.getText())) summaryPill.setText(summary);
                String rulesText = AutomationManager.autoTagRuleCount() + "/" + AutoTagPreferences.RULE_FLAGS.length + " on";
                if (!rulesText.contentEquals(rulesVal[0].getText())) rulesVal[0].setText(rulesText);
                String cpText = AutomationManager.autoTagGymMinCp() + " CP";
                if (!cpText.contentEquals(gymCpVal[0].getText())) gymCpVal[0].setText(cpText);
                String scanText = tags.scan != 0 ? "Stop scan" : "Start scan";
                if (!scanText.contentEquals(scanVal[0].getText())) scanVal[0].setText(scanText);
                String status = AutomationManager.autoTagStatus();
                String shown = status.isEmpty()
                    ? "Covers kept wild catches, Research, GO Pass and hatched Pokémon."
                    : status;
                if (!shown.contentEquals(statusTv.getText())) statusTv.setText(shown);
            } finally {
                syncing[0] = false;
            }
        };
        refresh.run();
        return refresh;
    }

    private static Runnable buildMultiAccountSection(Activity activity, Context ui,
            LinearLayout container, TextView summaryPill, Runnable[] refreshRef) {
        final boolean[] syncing = {false};

        Switch enableSwitch = new Switch(ui);
        enableSwitch.setText("Rotate through accounts cyclically");
        enableSwitch.setTextSize(13f);
        enableSwitch.setTextColor(AutomationDesign.textPrimary());
        enableSwitch.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 8),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 4));
        container.addView(enableSwitch);

        final TextView[] accountsVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Accounts & order", accountsVal, false, true, v ->
            editMultiAccountsOrder(activity, ui, () -> { if (refreshRef[0] != null) refreshRef[0].run(); }));

        String[] triggerLabels = {
            AutomationManagerMultiAccount.triggerLabel(AutomationManagerMultiAccount.TRIGGER_TIME),
            AutomationManagerMultiAccount.triggerLabel(AutomationManagerMultiAccount.TRIGGER_COMPLETION),
            AutomationManagerMultiAccount.triggerLabel(AutomationManagerMultiAccount.TRIGGER_BOTH)
        };
        final TextView[] triggerVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Switch trigger", triggerVal, false, true, v -> {
            AlertDialog dlg = Theme.builder(ui).setTitle("Switch trigger")
                .setSingleChoiceItems(triggerLabels, AutomationManagerMultiAccount.switchTrigger(), (dialog, which) -> {
                    AutomationManagerMultiAccount.setSwitchTrigger(which);
                    if (refreshRef[0] != null) refreshRef[0].run();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).create();
            DialogLifecycle.bind(activity, dlg, null);
            dlg.show();
            Theme.chrome(dlg);
        });

        final TextView[] playVal = new TextView[1];
        LinearLayout playRow = AutomationDesign.subRow(ui, container, "Play time per account", playVal, false, true, v ->
            promptBoundedNumber(activity, ui, "Play time per account (minutes)",
                "Active play time before switching (1–" + AutomationManagerMultiAccount.MAX_PLAY_MINUTES + " min).",
                AutomationManagerMultiAccount.playMinutes(),
                1, AutomationManagerMultiAccount.MAX_PLAY_MINUTES, n -> {
                    AutomationManagerMultiAccount.setPlayMinutes(n);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }));

        final TextView[] cyclesVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Cycle limit", cyclesVal, false, true, v ->
            promptBoundedNumber(activity, ui, "Cycle limit",
                "0 = Unlimited (runs until Stop). Or enter 1–" + AutomationManagerMultiAccount.MAX_ROTATION_CYCLES + " full cycles.",
                AutomationManagerMultiAccount.rotationCycles(),
                0, AutomationManagerMultiAccount.MAX_ROTATION_CYCLES, n -> {
                    AutomationManagerMultiAccount.setRotationCycles(n);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }));

        String[] cooldownLabels = {"Wait for cooldown", "Skip account"};
        final TextView[] cooldownVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Cooldown policy", cooldownVal, false, true, v -> {
            AlertDialog dlg = Theme.builder(ui).setTitle("Cooldown policy")
                .setSingleChoiceItems(cooldownLabels, AutomationManagerMultiAccount.cooldownMode(), (dialog, which) -> {
                    AutomationManagerMultiAccount.setCooldownMode(which);
                    if (refreshRef[0] != null) refreshRef[0].run();
                    dialog.dismiss();
                }).setNegativeButton("Cancel", null).create();
            DialogLifecycle.bind(activity, dlg, null);
            dlg.show();
            Theme.chrome(dlg);
        });

        final TextView[] watchdogVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Watchdog per account", watchdogVal, false, true, v ->
            promptBoundedNumber(activity, ui, "Watchdog timeout (minutes)",
                "0 = Off. Force switch if an account exceeds this total time (1–"
                    + AutomationManagerMultiAccount.MAX_PLAY_MINUTES + " min).",
                AutomationManagerMultiAccount.maxMinutesPerAccount(),
                0, AutomationManagerMultiAccount.MAX_PLAY_MINUTES, n -> {
                    AutomationManagerMultiAccount.setMaxMinutesPerAccount(n);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }));

        final TextView[] breakerVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Max consecutive failures", breakerVal, false, true, v ->
            promptBoundedNumber(activity, ui, "Circuit breaker limit",
                "0 = Off. Stop rotation after this many failed visits in a row (1–20).",
                AutomationManagerMultiAccount.maxConsecutiveFailures(),
                0, 20, n -> {
                    AutomationManagerMultiAccount.setMaxConsecutiveFailures(n);
                    if (refreshRef[0] != null) refreshRef[0].run();
                }));

        final TextView[] logVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Rotation log", logVal, false, true, v -> {
            String text = AutomationManagerMultiAccount.recentEventsText(30);
            AlertDialog dlg = Theme.builder(ui).setTitle("Multi-account log")
                .setMessage(text)
                .setNeutralButton("Clear", (d, w) -> {
                    AutomationManagerMultiAccount.clearEvents();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setPositiveButton("Close", null).create();
            DialogLifecycle.bind(activity, dlg, null);
            dlg.show();
            Theme.chrome(dlg);
        });

        TextView statusTv = new TextView(ui);
        statusTv.setTextSize(11.5f);
        statusTv.setTextColor(AutomationDesign.textMuted());
        statusTv.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 6),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 10));
        container.addView(statusTv);

        enableSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (syncing[0]) return;
            AutomationManagerMultiAccount.setSwitchedOn(checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });

        Runnable refresh = () -> {
            syncing[0] = true;
            try {
                boolean on = AutomationManagerMultiAccount.switchedOn();
                if (enableSwitch.isChecked() != on) enableSwitch.setChecked(on);
                String summary = AutomationManagerMultiAccount.summaryText();
                if (!summary.contentEquals(summaryPill.getText())) summaryPill.setText(summary);
                int selCount = AutomationManagerMultiAccount.selectedIds().size();
                int availCount = AutomationManagerMultiAccount.availableAccounts().size();
                String acctsText = selCount + " selected" + (availCount == 0 ? " (none usable)" : "");
                if (!acctsText.contentEquals(accountsVal[0].getText())) accountsVal[0].setText(acctsText);
                int trigger = AutomationManagerMultiAccount.switchTrigger();
                String trigText = AutomationManagerMultiAccount.triggerLabel(trigger);
                if (!trigText.contentEquals(triggerVal[0].getText())) triggerVal[0].setText(trigText);
                boolean needsTime = trigger == AutomationManagerMultiAccount.TRIGGER_TIME
                    || trigger == AutomationManagerMultiAccount.TRIGGER_BOTH;
                playRow.setVisibility(needsTime ? View.VISIBLE : View.GONE);
                String playText = AutomationManagerMultiAccount.playMinutes() + " min";
                if (!playText.contentEquals(playVal[0].getText())) playVal[0].setText(playText);
                int cycles = AutomationManagerMultiAccount.rotationCycles();
                String cycText = cycles == 0 ? "Unlimited" : (cycles + " cycle" + (cycles == 1 ? "" : "s"));
                if (!cycText.contentEquals(cyclesVal[0].getText())) cyclesVal[0].setText(cycText);
                String coolText = cooldownLabels[AutomationManagerMultiAccount.cooldownMode()];
                if (!coolText.contentEquals(cooldownVal[0].getText())) cooldownVal[0].setText(coolText);
                int wd = AutomationManagerMultiAccount.maxMinutesPerAccount();
                String wdText = wd == 0 ? "Off" : (wd + " min");
                if (!wdText.contentEquals(watchdogVal[0].getText())) watchdogVal[0].setText(wdText);
                int br = AutomationManagerMultiAccount.maxConsecutiveFailures();
                String brText = br == 0 ? "Off" : (br + " failures");
                if (!brText.contentEquals(breakerVal[0].getText())) breakerVal[0].setText(brText);
                logVal[0].setText("View");
                String status = AutomationManagerMultiAccount.statusText();
                if (!status.contentEquals(statusTv.getText())) statusTv.setText(status);
            } finally {
                syncing[0] = false;
            }
        };
        refresh.run();
        return refresh;
    }

    private static void editMultiAccountsOrder(Activity activity, Context ui, Runnable onSave) {
        java.util.List<AccountProfileStore.Profile> available = AutomationManagerMultiAccount.availableAccounts();
        if (available.isEmpty()) {
            Toast.makeText(ui, "Sign in to at least two accounts in Accounts first.", Toast.LENGTH_SHORT).show();
            return;
        }
        java.util.List<String> working = new java.util.ArrayList<>(AutomationManagerMultiAccount.selectedIds());
        java.util.Map<String, String> labels = new java.util.HashMap<>();
        for (AccountProfileStore.Profile p : available) {
            labels.put(p.id, (p.trainer != null && !p.trainer.isEmpty()) ? p.trainer : p.label);
        }

        LinearLayout container = column(ui);
        int pad = AutomationDesign.dp(ui, 12);
        container.setPadding(pad, 0, pad, pad);
        ScrollView scroll = new ScrollView(ui);
        LinearLayout listView = column(ui);
        scroll.addView(listView);
        container.addView(scroll);

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            listView.removeAllViews();
            // Selected accounts first, in rotation order with Up / Down controls.
            for (int i = 0; i < working.size(); i++) {
                final int pos = i;
                final String id = working.get(i);
                LinearLayout row = row(ui);
                row.setGravity(Gravity.CENTER_VERTICAL);
                CheckBox cb = new CheckBox(ui);
                cb.setChecked(true);
                cb.setText((i + 1) + ". " + labels.getOrDefault(id, id));
                cb.setTextColor(AutomationDesign.textPrimary());
                cb.setOnCheckedChangeListener((b, checked) -> {
                    if (!checked) {
                        working.remove(id);
                        rebuild[0].run();
                    }
                });
                row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));

                if (i > 0) {
                    Button up = new Button(ui);
                    up.setText("↑");
                    up.setMinWidth(0);
                    up.setMinimumWidth(0);
                    up.setOnClickListener(v -> {
                        working.remove(pos);
                        working.add(pos - 1, id);
                        rebuild[0].run();
                    });
                    row.addView(up);
                }
                if (i + 1 < working.size()) {
                    Button down = new Button(ui);
                    down.setText("↓");
                    down.setMinWidth(0);
                    down.setMinimumWidth(0);
                    down.setOnClickListener(v -> {
                        working.remove(pos);
                        working.add(pos + 1, id);
                        rebuild[0].run();
                    });
                    row.addView(down);
                }
                listView.addView(row);
            }
            // Unselected usable accounts below.
            for (AccountProfileStore.Profile p : available) {
                if (working.contains(p.id)) continue;
                CheckBox cb = new CheckBox(ui);
                cb.setChecked(false);
                cb.setText(labels.getOrDefault(p.id, p.id));
                cb.setTextColor(AutomationDesign.textMuted());
                cb.setOnCheckedChangeListener((b, checked) -> {
                    if (checked) {
                        working.add(p.id);
                        rebuild[0].run();
                    }
                });
                listView.addView(cb);
            }
            Theme.style(listView);
        };
        rebuild[0].run();

        AlertDialog dialog = Theme.builder(ui)
            .setTitle("Accounts & rotation order")
            .setMessage("Accounts rotate cyclically in this order.")
            .setView(container)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", (d, w) -> {
                AutomationManagerMultiAccount.setSelectedIds(working);
                onSave.run();
            }).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.show();
        Theme.chrome(dialog);
    }

    private interface IntConsumer { void accept(int value); }

    private static void promptBoundedNumber(Activity activity, Context ui, String title, String message,
                                            int current, int min, int max, IntConsumer onSave) {
        LinearLayout box = column(ui);
        int pad = AutomationDesign.dp(ui, 16);
        box.setPadding(pad, 0, pad, pad);
        EditText input = new EditText(ui);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setText(Integer.toString(current));
        box.addView(input);
        AlertDialog dialog = Theme.builder(ui).setTitle(title).setMessage(message).setView(box)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> {
            Theme.style(box);
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(btn -> {
                int parsed;
                try { parsed = Integer.parseInt(input.getText().toString().trim()); }
                catch (NumberFormatException invalid) { parsed = -1; }
                if (parsed < min || parsed > max) {
                    input.setError("Enter " + min + "–" + max);
                    return;
                }
                onSave.accept(parsed);
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static LinearLayout tier1Card(Context ui) {
        LinearLayout card = column(ui);
        card.setBackground(AutomationDesign.tier1Background(ui));
        int p = AutomationDesign.dp(ui, 12);
        card.setPadding(p, p, p, p);
        return card;
    }

    private static LinearLayout.LayoutParams cardMargins(Context ui) {
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.bottomMargin = AutomationDesign.dp(ui, 10);
        return lp;
    }

    private static LinearLayout disclosure(Context ui, LinearLayout parent, int iconKind,
                                           String title, TextView pill, boolean openByDefault) {
        LinearLayout card = column(ui);
        card.setBackground(openByDefault
            ? AutomationDesign.tier2ActiveBackground(ui)
            : AutomationDesign.tier2Background(ui));
        LinearLayout.LayoutParams cardLp = new LinearLayout.LayoutParams(-1, -2);
        cardLp.bottomMargin = AutomationDesign.dp(ui, 8);
        parent.addView(card, cardLp);

        LinearLayout header = row(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 10),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 10));
        header.setMinimumHeight(AutomationDesign.dp(ui, SettingsUi.rowMinHeight(ui)));
        header.setBackground(SettingsUi.pressable(ui));
        header.setFocusable(true);

        AutomationDesign.SectionIcon icon = new AutomationDesign.SectionIcon(ui, iconKind);
        LinearLayout.LayoutParams iconLp = new LinearLayout.LayoutParams(
            AutomationDesign.dp(ui, 20), AutomationDesign.dp(ui, 20));
        iconLp.rightMargin = AutomationDesign.dp(ui, 10);
        header.addView(icon, iconLp);

        TextView label = SettingsUi.text(ui, title, (int) Theme.TYPE_BODY, AutomationDesign.textPrimary());
        label.setTypeface(Theme.medium());
        label.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));

        LinearLayout.LayoutParams pillLp = new LinearLayout.LayoutParams(-2, -2);
        pillLp.rightMargin = AutomationDesign.dp(ui, 8);
        header.addView(pill, pillLp);

        SettingsUi.Chevron chevron = new SettingsUi.Chevron(ui);
        chevron.open = openByDefault;
        header.addView(chevron, new LinearLayout.LayoutParams(
            AutomationDesign.dp(ui, 16), AutomationDesign.dp(ui, 16)));
        card.addView(header);

        LinearLayout content = column(ui);
        content.setShowDividers(LinearLayout.SHOW_DIVIDER_BEGINNING | LinearLayout.SHOW_DIVIDER_MIDDLE);
        content.setDividerDrawable(SettingsUi.hairline(ui));
        content.setVisibility(openByDefault ? View.VISIBLE : View.GONE);
        describeSection(header, title, openByDefault);
        header.setOnClickListener(view -> {
            boolean open = content.getVisibility() != View.VISIBLE;
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            card.setBackground(open
                ? AutomationDesign.tier2ActiveBackground(ui)
                : AutomationDesign.tier2Background(ui));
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

    private static Button styledButton(Context ui, String title, boolean danger) {
        Button button = new Button(ui);
        button.setText(title);
        button.setAllCaps(false);
        button.setTextSize(14);
        button.setTypeface(Theme.medium());
        button.setTextColor(Color.WHITE);
        button.setStateListAnimator(null);
        button.setMinHeight(AutomationDesign.dp(ui, 44));
        button.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, danger)));
        return button;
    }

    private static CheckBox checkBox(LinearLayout parent, String title) {
        Context ui = parent.getContext();
        CheckBox box = new CheckBox(ui);
        box.setText(title);
        box.setTextColor(AutomationDesign.textPrimary());
        box.setMinHeight(AutomationDesign.dp(ui, SettingsUi.rowMinHeight(ui)));
        box.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 6),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 6));
        SettingsUi.styleTree(ui, box);
        parent.addView(box);
        return box;
    }

    private static LinearLayout column(Context ui) {
        LinearLayout column = new LinearLayout(ui);
        column.setOrientation(LinearLayout.VERTICAL);
        return column;
    }

    private static LinearLayout row(Context ui) {
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        return row;
    }

    private static Runnable slider(LinearLayout parent, String title, AutomationManagerPreferences.Setting setting,
                                   String unit, Runnable onChange) {
        Context ui = parent.getContext();
        LinearLayout header = row(ui);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 8),
            AutomationDesign.dp(ui, 12), 0);
        TextView label = SettingsUi.text(ui, title, 13, AutomationDesign.textPrimary());
        header.addView(label, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView readout = SettingsUi.text(ui, "", 13, AutomationDesign.teal());
        readout.setTypeface(Theme.medium());
        readout.setPadding(AutomationDesign.dp(ui, 8), 0, 0, 0);
        header.addView(readout);
        parent.addView(header);
        SeekBar bar = new SeekBar(ui);
        AutomationDesign.styleSeekBar(bar);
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
