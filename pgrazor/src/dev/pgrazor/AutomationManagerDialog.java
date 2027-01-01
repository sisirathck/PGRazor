package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.ClipData;
import android.content.Context;
import android.graphics.Color;
import android.graphics.drawable.ColorDrawable;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.InputType;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.DragEvent;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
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

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.UUID;
import java.util.function.Consumer;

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
        final Runnable[] activitiesRefresh = new Runnable[1];
        Runnable updateRun = () -> {
            boolean multiRunning = AutomationManagerMultiAccount.running();
            boolean active = AutomationManager.active() || multiRunning;
            boolean raidReview = AutomationManager.pendingRaidReview() != null;
            boolean activityReview = AutomationManager.interruptedActivityReview();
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
                primaryBtn.setText(raidReview ? "Review raid" : activityReview ? "Review activity" : "Resume");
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
            String activityStatus = AutomationManager.active() ? AutomationManager.currentActivityStatus() : "";
            boolean hasActivities = !AutomationManager.activities().isEmpty();
            String status = !active
                ? (hasActivities ? "Ready to run your stacked activities." : "Add an activity to start Automation Manager.")
                : (raidReview || activityReview ? activityStatus : paused ? "Paused — tap Resume to continue."
                    : (!multi.isEmpty() ? multi + (activityStatus.isEmpty() ? "" : "\n" + activityStatus)
                        : (!activityStatus.isEmpty() ? activityStatus
                            : (hasActivities ? "Starting activity…" : "Add an activity first."))));
            if (!status.contentEquals(walkStatus.getText())) walkStatus.setText(status);
            if (autoTagRefresh[0] != null) autoTagRefresh[0].run();
            if (multiRefresh[0] != null) multiRefresh[0].run();
            if (activitiesRefresh[0] != null) activitiesRefresh[0].run();
        };

        primaryBtn.setOnClickListener(view -> {
            if (!AutomationManager.active() && !AutomationManagerMultiAccount.running()) {
                String error = Control.startAutomationManager();
                if (error != null) Toast.makeText(ui, error, Toast.LENGTH_SHORT).show();
            } else if (AutomationManager.active() && AutomationManager.paused()) {
                AutomationManager.RaidReview review = AutomationManager.pendingRaidReview();
                if (review == null && AutomationManager.interruptedActivityReview()) {
                    AlertDialog confirm = Theme.builder(ui).setTitle("Continue after this activity?")
                        .setMessage("Check its result and return to the map on the same account. Continuing records this activity as interrupted.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Skip and resume", (d, button) -> {
                            String error = AutomationManager.acknowledgeInterruptedActivity();
                            if (error == null) Control.resumeAutomationManager();
                            else Toast.makeText(ui, error, Toast.LENGTH_LONG).show();
                            updateRun.run();
                        }).show();
                    Theme.chrome(confirm);
                } else if (review == null) {
                    Control.resumeAutomationManager();
                } else {
                    AlertDialog confirm = Theme.builder(ui).setTitle("Continue after this raid?")
                        .setMessage("Return to the map on the same account after checking the raid and any bonus encounter. Continuing skips this Auto-Raid activity.")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Skip and resume", (d, button) -> {
                            String error = AutomationManager.acknowledgeRaidReview(review);
                            if (error == null) {
                                Control.event("auto-raid-review", "Raid reviewed; skipping the activity");
                                Control.resumeAutomationManager();
                            } else {
                                Toast.makeText(ui, error, Toast.LENGTH_LONG).show();
                            }
                            updateRun.run();
                        }).show();
                    Theme.chrome(confirm);
                }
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

        // ── Activities (Tier 1 card with header Add button & ordered stack) ──
        LinearLayout activitiesHeader = row(ui);
        activitiesHeader.setGravity(Gravity.CENTER_VERTICAL);
        activitiesHeader.setPadding(0, AutomationDesign.dp(ui, 8), 0, AutomationDesign.dp(ui, 6));
        TextView activitiesLabel = AutomationDesign.eyebrow(ui, "ACTIVITIES");
        activitiesHeader.addView(activitiesLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        Button planPasses = new Button(ui);
        planPasses.setAllCaps(false);
        planPasses.setTextSize(12f);
        planPasses.setTypeface(Theme.medium());
        planPasses.setTextColor(AutomationDesign.teal());
        planPasses.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 8f)));
        planPasses.setPadding(AutomationDesign.dp(ui, 8), 0, AutomationDesign.dp(ui, 8), 0);
        planPasses.setStateListAnimator(null);
        planPasses.setContentDescription("Full plan cycles per account visit");
        LinearLayout.LayoutParams planPassesParams = new LinearLayout.LayoutParams(-2, AutomationDesign.dp(ui, 36));
        planPassesParams.rightMargin = AutomationDesign.dp(ui, 6);
        activitiesHeader.addView(planPasses, planPassesParams);
        Button addActivityBtn = new Button(ui);
        addActivityBtn.setAllCaps(false);
        addActivityBtn.setText("+ Add");
        addActivityBtn.setTextSize(12f);
        addActivityBtn.setTypeface(Theme.medium());
        addActivityBtn.setTextColor(AutomationDesign.teal());
        addActivityBtn.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 8f)));
        addActivityBtn.setStateListAnimator(null);
        addActivityBtn.setPadding(AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 4),
            AutomationDesign.dp(ui, 12), AutomationDesign.dp(ui, 4));
        activitiesHeader.addView(addActivityBtn, new LinearLayout.LayoutParams(-2, AutomationDesign.dp(ui, 30)));
        body.addView(activitiesHeader);

        LinearLayout activitiesCard = tier1Card(ui);
        activitiesCard.setPadding(AutomationDesign.dp(ui, 8), AutomationDesign.dp(ui, 8),
            AutomationDesign.dp(ui, 8), AutomationDesign.dp(ui, 8));
        LinearLayout activitiesList = column(ui);
        activitiesCard.addView(activitiesList);
        body.addView(activitiesCard, cardMargins(ui));

        ActivityRows planRows = new ActivityRows(null);
        Runnable redraw = buildActivitiesSection(activity, ui, activitiesList, activitiesRefresh, planRows);
        activitiesRefresh[0] = () -> {
            int cycles = AutomationManager.get(PLAN_CYCLES);
            planPasses.setText(cycles == 0 ? "Plan ∞" : "Plan " + cycles + "×");
            planPasses.setEnabled(!planLocked());
            planPasses.setAlpha(planPasses.isEnabled() ? 1f : 0.6f);
            redraw.run();
        };
        planPasses.setOnClickListener(view -> editCycles(activity, "Plan cycles per account visit",
            "Repeat the full plan on each visit. 0 runs until a rotation trigger or Stop.",
            AutomationManager.get(PLAN_CYCLES), 0, value -> {
                if (!planLocked()) AutomationManager.set(PLAN_CYCLES, value);
                activitiesRefresh[0].run();
            }));
        addActivityBtn.setOnClickListener(view -> openAddActivityPicker(activity, ui, planRows, activitiesRefresh[0]));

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

    private static void installActivityUiBridge(Activity activity, Runnable[] refresh) {
        AutomationStepRegistry.setUiBridge((id, rawActivity) -> {
            Activity target = rawActivity instanceof Activity ? (Activity) rawActivity : activity;
            if ("research".equals(id)) ResearchSettings.show(target);
            else if ("auto_route".equals(id)) GameRoutesDialog.show(target);
            else if ("auto_gym".equals(id)) AutoGymDialog.show(target);
            else if ("auto_raid".equals(id)) AutoRaidDialog.show(target);
            else if ("auto_rocket".equals(id)) AutoRocketDialog.show(target);
            else if ("auto_max".equals(id)) AutoMaxDialog.show(target);
            else if ("shundo_sniper".equals(id)) ShundoSniper.show(target);
            else if ("gifts".equals(id)) GiftBatchDialog.show(target);
            else if ("ez_dailies".equals(id)) EzDailiesDialog.show(target);
            else if ("auto_walk".equals(id)) {
                java.util.List<AutomationManagerPlan.Step> list = AutomationManager.activities();
                for (int i = 0; i < list.size(); i++) {
                    if (list.get(i).kind == AutomationManagerPlan.Kind.WALK) {
                        editWalkStep(target, new ActivityRows(null), list.get(i),
                            () -> { if (refresh[0] != null) refresh[0].run(); });
                        return;
                    }
                }
            }
        });
    }

    private static boolean planLocked() {
        return AutomationManager.active() || AutomationManagerMultiAccount.running();
    }

    /** Editors operate on the top-level plan or on one Set's owned activities. */
    private static final class ActivityRows {
        final String setId;
        int initialPasses = 1;

        ActivityRows(String setId) { this.setId = setId; }

        List<AutomationManagerPlan.Step> get() {
            List<AutomationManagerPlan.Step> plan = AutomationManager.activities();
            if (setId == null) return plan;
            int index = indexOf(plan, setId);
            return index < 0 ? Collections.emptyList() : plan.get(index).children;
        }

        void save(List<AutomationManagerPlan.Step> rows) {
            if (planLocked()) return;
            if (setId == null) {
                AutomationManager.setActivities(rows);
                return;
            }
            // Keep the Set intact if its last child would be removed.
            if (rows.isEmpty()) return;
            List<AutomationManagerPlan.Step> plan = new ArrayList<>(AutomationManager.activities());
            int index = indexOf(plan, setId);
            if (index >= 0) plan.set(index, plan.get(index).withChildren(rows));
            else if (plan.size() < AutomationManagerPlan.LIMIT) {
                plan.add(AutomationManagerPlan.Step.set(setId, initialPasses, rows));
            }
            AutomationManager.setActivities(plan);
        }

        void saveStep(AutomationManagerPlan.Step original, AutomationManagerPlan.Step updated) {
            List<AutomationManagerPlan.Step> rows = new ArrayList<>(get());
            if (original == null) {
                if (rows.size() == AutomationManagerPlan.LIMIT) return;
                rows.add(updated);
            } else {
                int index = indexOf(rows, original.id);
                if (index < 0) return;
                rows.set(index, updated);
            }
            save(rows);
        }

        void move(String from, String to) {
            List<AutomationManagerPlan.Step> rows = new ArrayList<>(get());
            int source = indexOf(rows, from), target = indexOf(rows, to);
            if (source < 0 || target < 0 || source == target) return;
            rows.add(target, rows.remove(source));
            save(rows);
        }

        private static int indexOf(List<AutomationManagerPlan.Step> rows, String id) {
            for (int i = 0; i < rows.size(); i++) {
                if (rows.get(i).id.equals(id)) return i;
            }
            return -1;
        }
    }

    private static final class RowDrag {
        final Object list;
        final String id;

        RowDrag(Object list, String id) {
            this.list = list;
            this.id = id;
        }
    }

    private static Runnable buildActivitiesSection(Activity activity, Context ui, LinearLayout list,
                                                   Runnable[] refresh, ActivityRows rows) {
        if (rows.setId == null) installActivityUiBridge(activity, refresh);
        final String[] lastKey = {""};
        return () -> {
            List<AutomationManagerPlan.Step> steps = rows.get();
            boolean running = planLocked();
            StringBuilder key = new StringBuilder();
            key.append(running ? "1" : "0").append('|');
            key.append(ResearchSettings.automating() ? "R1" : "R0").append('|');
            for (AutomationManagerPlan.Step step : steps) key.append(step.encode()).append(';');
            String current = key.toString();
            if (current.equals(lastKey[0])) return;
            lastKey[0] = current;

            list.removeAllViews();
            if (steps.isEmpty()) {
                TextView empty = SettingsUi.caption(ui, "No activities added. Tap + Add to stack one.");
                int inset = AutomationDesign.dp(ui, 8);
                empty.setPadding(inset, inset, inset, inset);
                list.addView(empty);
                return;
            }
            for (int i = 0; i < steps.size(); i++) {
                AutomationManagerPlan.Step step = steps.get(i);
                LinearLayout item = row(ui);
                item.setGravity(Gravity.CENTER_VERTICAL);
                item.setBackground(AutomationDesign.tier2Background(ui));
                int pad = AutomationDesign.dp(ui, 10);
                item.setPadding(pad, pad, AutomationDesign.dp(ui, 6), pad);
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                if (i > 0) params.topMargin = AutomationDesign.dp(ui, 6);

                TextView handle = new TextView(ui);
                handle.setText("≡");
                handle.setTextSize(18f);
                handle.setGravity(Gravity.CENTER);
                handle.setTextColor(AutomationDesign.teal());
                handle.setContentDescription("Drag to reorder " + step.title());
                LinearLayout.LayoutParams handleParams = new LinearLayout.LayoutParams(
                    AutomationDesign.dp(ui, 30), AutomationDesign.dp(ui, 36));
                handleParams.rightMargin = AutomationDesign.dp(ui, 6);
                item.addView(handle, handleParams);

                LinearLayout info = column(ui);
                TextView title = new TextView(ui);
                title.setText((i + 1) + ". " + step.title());
                title.setTextSize(14f);
                title.setTypeface(Theme.medium());
                title.setTextColor(AutomationDesign.textPrimary());
                info.addView(title);
                TextView subtitle = SettingsUi.caption(ui, stepSummary(step) + (step.runOnce ? " · Run once" : ""));
                subtitle.setTextColor(AutomationDesign.textMuted());
                info.addView(subtitle);
                info.setOnClickListener(v -> openStepSettings(activity, rows, step, refresh[0]));
                item.addView(info, new LinearLayout.LayoutParams(0, -2, 1f));

                enableActivityDrag(rows, step, item, handle, refresh, running);
                if (i > 0) {
                    String before = steps.get(i - 1).id;
                    item.addView(activityActionBtn(ui, "↑", "Move " + step.title() + " up",
                        AutomationDesign.textPrimary(), !running, () -> {
                            rows.move(step.id, before);
                            refresh[0].run();
                        }));
                }
                if (i < steps.size() - 1) {
                    String after = steps.get(i + 1).id;
                    item.addView(activityActionBtn(ui, "↓", "Move " + step.title() + " down",
                        AutomationDesign.textPrimary(), !running, () -> {
                            rows.move(step.id, after);
                            refresh[0].run();
                        }));
                }
                item.addView(activityActionBtn(ui, "⋯", "Options for " + step.title(),
                    AutomationDesign.textPrimary(), !running, () -> showRowOptions(activity, rows, step, refresh[0])));
                list.addView(item, params);
            }
        };
    }

    private static void enableActivityDrag(ActivityRows rows, AutomationManagerPlan.Step step,
                                           View item, View handle, Runnable[] refresh, boolean running) {
        handle.setAlpha(running ? 0.35f : 1f);
        if (running) return;
        enableRowDrag(rows, step.id, step.title(), item, handle, from -> {
            rows.move(from, step.id);
            item.post(refresh[0]);
        }, () -> !planLocked());
    }

    private static void enableRowDrag(Object list, String id, String label, View item, View handle,
                                      Consumer<String> drop, java.util.function.BooleanSupplier enabled) {
        java.util.function.BooleanSupplier start = () -> enabled.getAsBoolean() && item.startDragAndDrop(
            ClipData.newPlainText("Reorder", label), new View.DragShadowBuilder(item), new RowDrag(list, id), 0);
        handle.setOnLongClickListener(view -> start.getAsBoolean());
        int slop = ViewConfiguration.get(handle.getContext()).getScaledTouchSlop();
        handle.setOnTouchListener(new View.OnTouchListener() {
            private float downX, downY;

            @Override public boolean onTouch(View view, MotionEvent event) {
                switch (event.getActionMasked()) {
                    case MotionEvent.ACTION_DOWN:
                        if (!enabled.getAsBoolean()) return false;
                        downX = event.getX();
                        downY = event.getY();
                        // Grabbing the handle owns this gesture. Touching the rest of the row still scrolls.
                        view.getParent().requestDisallowInterceptTouchEvent(true);
                        return false;
                    case MotionEvent.ACTION_MOVE:
                        if (Math.abs(event.getX() - downX) <= slop && Math.abs(event.getY() - downY) <= slop)
                            return false;
                        view.cancelLongPress();
                        view.setPressed(false);
                        return start.getAsBoolean();
                    case MotionEvent.ACTION_UP:
                    case MotionEvent.ACTION_CANCEL:
                        view.getParent().requestDisallowInterceptTouchEvent(false);
                        return false;
                    default:
                        return false;
                }
            }
        });
        item.setOnDragListener((view, event) -> {
            if (!(event.getLocalState() instanceof RowDrag)) return false;
            RowDrag drag = (RowDrag) event.getLocalState();
            if (drag.list != list) return false;
            switch (event.getAction()) {
                case DragEvent.ACTION_DRAG_ENTERED:
                    view.setAlpha(0.65f);
                    break;
                case DragEvent.ACTION_DRAG_EXITED:
                case DragEvent.ACTION_DRAG_ENDED:
                    view.setAlpha(1f);
                    break;
                case DragEvent.ACTION_DROP:
                    view.setAlpha(1f);
                    if (!enabled.getAsBoolean()) return false;
                    if (!id.equals(drag.id)) drop.accept(drag.id);
                    break;
                default:
                    break;
            }
            return true;
        });
    }

    private static void showRowOptions(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable refresh) {
        if (planLocked()) return;
        List<String> choices = new ArrayList<>();
        if (rows.get().size() < AutomationManagerPlan.LIMIT) choices.add("Duplicate");
        if (step.kind != AutomationManagerPlan.Kind.SET) choices.add(step.runOnce ? "Allow repeats" : "Run once per visit");
        if (rows.setId == null || rows.get().size() > 1) choices.add("Remove");
        if (choices.isEmpty()) return;
        AlertDialog dialog = Theme.builder(Theme.wrap(activity)).setTitle(step.title())
            .setItems(choices.toArray(new String[0]), (d, which) -> {
                List<AutomationManagerPlan.Step> updated = new ArrayList<>(rows.get());
                int index = ActivityRows.indexOf(updated, step.id);
                if (index < 0 || planLocked()) return;
                AutomationManagerPlan.Step current = updated.get(index);
                switch (choices.get(which)) {
                    case "Duplicate":
                        if (updated.size() < AutomationManagerPlan.LIMIT) updated.add(index + 1, current.duplicate());
                        break;
                    case "Remove": updated.remove(index); break;
                    default: updated.set(index, current.withRunOnce(!current.runOnce)); break;
                }
                rows.save(updated);
                refresh.run();
            }).setNegativeButton("Cancel", null).show();
        Theme.chrome(dialog);
    }

    private static void editCycles(Activity activity, String title, String description, int current, int minimum,
                                   java.util.function.IntConsumer save) {
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int padding = AutomationDesign.dp(ui, 16);
        body.setPadding(padding, 0, padding, padding);
        body.addView(SettingsUi.caption(ui, description));
        EditText input = new EditText(ui);
        input.setInputType(InputType.TYPE_CLASS_NUMBER);
        input.setSingleLine(true);
        input.setContentDescription(title);
        input.setText(Integer.toString(current));
        body.addView(input);
        AlertDialog dialog = Theme.builder(ui).setTitle(title).setView(body)
            .setPositiveButton("Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> {
            Theme.style(body);
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                int value;
                try { value = Integer.parseInt(input.getText().toString().trim()); }
                catch (NumberFormatException invalid) { value = minimum - 1; }
                if (value < minimum || value > AutomationManagerPreferences.MAX_CYCLES) {
                    input.setError("Enter " + minimum + "–" + AutomationManagerPreferences.MAX_CYCLES);
                    return;
                }
                save.accept(value);
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static void showActivitySet(Activity activity, AutomationManagerPlan.Step set, Runnable parentRefresh) {
        Context ui = Theme.wrap(activity);
        ActivityRows rows = new ActivityRows(set == null ? UUID.randomUUID().toString() : set.id);
        ActivityRows plan = new ActivityRows(null);
        LinearLayout body = column(ui);
        int padding = AutomationDesign.dp(ui, 12);
        body.setPadding(padding, 0, padding, padding);
        LinearLayout actions = row(ui);
        Button passes = new Button(ui);
        passes.setAllCaps(false);
        passes.setEnabled(!planLocked());
        actions.addView(passes, new LinearLayout.LayoutParams(0, -2, 1f));
        Button add = new Button(ui);
        add.setText("+ Add");
        add.setAllCaps(false);
        add.setEnabled(!planLocked());
        actions.addView(add, new LinearLayout.LayoutParams(-2, -2));
        Button copy = new Button(ui);
        copy.setText("Copy from plan");
        copy.setAllCaps(false);
        actions.addView(copy, new LinearLayout.LayoutParams(-2, -2));
        body.addView(actions);
        LinearLayout list = column(ui);
        body.addView(list);
        Runnable[] refresh = new Runnable[1];
        Runnable redraw = buildActivitiesSection(activity, ui, list, refresh, rows);
        refresh[0] = () -> {
            List<AutomationManagerPlan.Step> top = plan.get();
            int index = ActivityRows.indexOf(top, rows.setId);
            int count = index < 0 ? rows.initialPasses : top.get(index).count;
            passes.setText(count + (count == 1 ? " pass" : " passes"));
            copy.setEnabled(!planLocked() && top.stream().anyMatch(step -> step.kind != AutomationManagerPlan.Kind.SET));
            redraw.run();
            parentRefresh.run();
        };
        passes.setOnClickListener(view -> {
            List<AutomationManagerPlan.Step> top = plan.get();
            int index = ActivityRows.indexOf(top, rows.setId);
            int count = index < 0 ? rows.initialPasses : top.get(index).count;
            editCycles(activity, "Activity Set passes", "Run these activities together before moving to the next activity.",
                count, 1, value -> {
                    if (planLocked()) return;
                    List<AutomationManagerPlan.Step> latest = plan.get();
                    int current = ActivityRows.indexOf(latest, rows.setId);
                    if (current < 0) rows.initialPasses = value;
                    else {
                        AutomationManagerPlan.Step group = latest.get(current);
                        plan.saveStep(group, group.withCount(value));
                    }
                    refresh[0].run();
                });
        });
        add.setOnClickListener(view -> openAddActivityPicker(activity, ui, rows, refresh[0]));
        copy.setOnClickListener(view -> {
            List<AutomationManagerPlan.Step> sources = new ArrayList<>();
            for (AutomationManagerPlan.Step source : plan.get()) {
                if (source.kind != AutomationManagerPlan.Kind.SET) sources.add(source);
            }
            String[] names = new String[sources.size()];
            for (int i = 0; i < names.length; i++) {
                AutomationManagerPlan.Step source = sources.get(i);
                names[i] = source.title() + " · " + source.summary();
            }
            AlertDialog choices = Theme.builder(ui).setTitle("Copy activity into Set").setItems(names, (d, which) -> {
                rows.saveStep(null, sources.get(which).duplicate());
                refresh[0].run();
            }).setNegativeButton("Cancel", null).show();
            Theme.chrome(choices);
        });
        ScrollView scroll = new ScrollView(ui);
        scroll.addView(body);
        AlertDialog dialog = Theme.builder(ui).setTitle("Activity Set").setView(scroll)
            .setPositiveButton("Done", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> { Theme.style(body); Theme.chrome(dialog); });
        refresh[0].run();
        dialog.show();
    }

    private static String stepSummary(AutomationManagerPlan.Step step) {
        if (step.kind == AutomationManagerPlan.Kind.RESEARCH) {
            return ResearchSettings.automating()
                ? "Active · tap to edit checkboxes"
                : "Off · tap to tick checkboxes";
        }
        return step.summary() + (step.imported && step.kind != AutomationManagerPlan.Kind.ARCHIVED
            ? " · Imported settings" : "");
    }

    private static View activityActionBtn(Context ui, String label, String desc,
                                          int color, boolean enabled, Runnable action) {
        TextView btn = new TextView(ui);
        btn.setText(label);
        btn.setTextSize(14f);
        btn.setTypeface(Theme.medium());
        btn.setGravity(Gravity.CENTER);
        btn.setTextColor(color);
        btn.setAlpha(enabled ? 1f : 0.35f);
        btn.setContentDescription(desc);
        btn.setMinimumWidth(AutomationDesign.dp(ui, 30));
        btn.setMinimumHeight(AutomationDesign.dp(ui, 30));
        btn.setPadding(AutomationDesign.dp(ui, 6), AutomationDesign.dp(ui, 4),
            AutomationDesign.dp(ui, 6), AutomationDesign.dp(ui, 4));
        btn.setOnClickListener(v -> {
            if (!enabled) {
                Toast.makeText(ui, "Stop Automation Manager before reordering or removing activities.",
                    Toast.LENGTH_SHORT).show();
                return;
            }
            action.run();
        });
        return btn;
    }

    private static void openStepSettings(Activity activity, ActivityRows rows,
                                         AutomationManagerPlan.Step step, Runnable refresh) {
        if (step.kind == AutomationManagerPlan.Kind.SET) {
            showActivitySet(activity, step, refresh);
        } else {
            editStep(activity, rows, step.kind, step, refresh);
        }
    }

    private static void editStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Kind kind,
                                 AutomationManagerPlan.Step step, Runnable saved) {
        switch (kind) {
            case WALK: editWalkStep(activity, rows, step, saved); break;
            case ROUTE: editRouteStep(activity, rows, step, saved); break;
            case GYM: editGymStep(activity, rows, step, saved); break;
            case RAID: editRaidStep(activity, rows, step, saved); break;
            case ROCKET: editRocketStep(activity, rows, step, saved); break;
            case MAX: editMaxStep(activity, rows, step, saved); break;
            case SNIPER: editSniperStep(activity, rows, step, saved); break;
            case GIFTS:
                if (rows.setId != null) editSetGifts(activity, rows, step, saved);
                else if (step == null) addSimpleStep(rows, kind, saved);
                else GiftBatchDialog.show(activity);
                break;
            case DAILIES:
                if (rows.setId != null) editSetDailies(activity, rows, step, saved);
                else if (step == null) addSimpleStep(rows, kind, saved);
                else EzDailiesDialog.show(activity);
                break;
            case RESEARCH:
                if (step == null) {
                    ResearchSettings.enableAllForManager();
                    addSimpleStep(rows, kind, saved);
                } else ResearchSettings.show(activity);
                break;
            default: break;
        }
    }

    private static void addSimpleStep(ActivityRows rows, AutomationManagerPlan.Kind kind, Runnable saved) {
        rows.saveStep(null, AutomationManagerPlan.Step.create(kind));
        saved.run();
    }

    private static void editSetGifts(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        Properties options = step == null ? new Properties() : step.configProperties();
        CheckBox full = new CheckBox(ui);
        full.setText("Open gifts with a full item bag");
        full.setChecked(Boolean.parseBoolean(options.getProperty("giftBatchFullBag",
            Boolean.toString(GiftBatchSettings.fullBagDefault()))));
        body.addView(full);
        CheckBox pin = new CheckBox(ui);
        pin.setText("Pin postcards");
        pin.setChecked(Boolean.parseBoolean(options.getProperty("giftBatchPinPostcards",
            Boolean.toString(GiftBatchSettings.pinPostcardsDefault()))));
        body.addView(pin);
        AlertDialog dialog = Theme.builder(ui).setTitle("Send & Open Gifts").setView(body)
            .setPositiveButton(step == null ? "Add" : "Save", (d, button) -> {
                options.setProperty("giftBatchFullBag", Boolean.toString(full.isChecked()));
                options.setProperty("giftBatchPinPostcards", Boolean.toString(pin.isChecked()));
                AutomationManagerPlan.Step row = step == null
                    ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GIFTS) : step;
                rows.saveStep(step, row.withConfig(AutomationManagerPlan.encodeConfig(options)));
                saved.run();
            }).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> { Theme.style(body); Theme.chrome(dialog); });
        dialog.show();
    }

    private static void editSetDailies(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        Context ui = Theme.wrap(activity);
        EzDailies.Step[] daily = EzDailies.ORDER;
        String[] labels = new String[daily.length];
        boolean[] selected = new boolean[daily.length];
        int mask = step == null || step.dailyMask == 0 ? EzDailies.steps() : step.dailyMask;
        for (int i = 0; i < daily.length; i++) {
            labels[i] = daily[i].label;
            selected[i] = (mask & daily[i].bit()) != 0;
        }
        AlertDialog dialog = Theme.builder(ui).setTitle("EZ Button Dailies")
            .setMultiChoiceItems(labels, selected, (d, which, checked) -> selected[which] = checked)
            .setPositiveButton(step == null ? "Add" : "Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> {
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                int tasks = 0;
                for (int i = 0; i < daily.length; i++) if (selected[i]) tasks |= daily[i].bit();
                if (tasks == 0) {
                    Toast.makeText(ui, "Choose at least one daily task.", Toast.LENGTH_SHORT).show();
                    return;
                }
                AutomationManagerPlan.Step row = step == null
                    ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.DAILIES) : step;
                rows.saveStep(step, row.withDailyMask(tasks));
                saved.run();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    private static void openAddActivityPicker(Activity activity, Context ui, ActivityRows rows, Runnable refresh) {
        if (planLocked()) {
            Toast.makeText(ui, "Stop Automation Manager before adding activities.", Toast.LENGTH_SHORT).show();
            return;
        }
        if (rows.get().size() >= AutomationManagerPlan.LIMIT) {
            Toast.makeText(ui, "Maximum of " + AutomationManagerPlan.LIMIT + " activities reached.",
                Toast.LENGTH_SHORT).show();
            return;
        }
        LinearLayout body = column(ui);
        int horizontalPad = AutomationDesign.dp(ui, 16);
        body.setPadding(AutomationDesign.dp(ui, 12), 0, AutomationDesign.dp(ui, 12),
            AutomationDesign.dp(ui, 8));
        final AlertDialog[] holder = new AlertDialog[1];
        for (final AutomationStepRegistry.AutomationStepAdapter adapter : AutomationStepRegistry.all()) {
            LinearLayout item = row(ui);
            item.setGravity(Gravity.CENTER_VERTICAL);
            item.setBackground(SettingsUi.pressable(ui));
            item.setPadding(horizontalPad, AutomationDesign.dp(ui, 9), horizontalPad,
                AutomationDesign.dp(ui, 9));
            item.setMinimumHeight(AutomationDesign.dp(ui, 64));
            item.setContentDescription(adapter.label() + ". " + adapter.subtitle());
            LinearLayout text = column(ui);
            TextView label = new TextView(ui);
            label.setText(adapter.label());
            label.setTextSize(14f);
            label.setTypeface(Theme.medium());
            label.setTextColor(AutomationDesign.textPrimary());
            text.addView(label);
            TextView sub = SettingsUi.caption(ui, adapter.subtitle());
            sub.setTextColor(AutomationDesign.textMuted());
            sub.setSingleLine(true);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            sub.setPadding(0, AutomationDesign.dp(ui, 3), 0, 0);
            text.addView(sub);
            item.addView(text, new LinearLayout.LayoutParams(0, -2, 1f));
            TextView arrow = new TextView(ui);
            arrow.setText("›");
            arrow.setTextSize(22f);
            arrow.setTextColor(AutomationDesign.textMuted());
            arrow.setPadding(AutomationDesign.dp(ui, 12), 0, 0, 0);
            item.addView(arrow);
            item.setOnClickListener(v -> {
                AutomationManagerPlan.Kind kind = AutomationManagerPlan.Kind.fromId(adapter.id());
                if (holder[0] != null) holder[0].dismiss();
                editStep(activity, rows, kind, null, refresh);
            });
            if (body.getChildCount() > 0) body.addView(AutomationDesign.divider(ui));
            body.addView(item, new LinearLayout.LayoutParams(-1, -2));
        }
        if (rows.setId == null) {
            Button set = new Button(ui);
            set.setAllCaps(false);
            set.setText("Activity Set");
            set.setOnClickListener(v -> {
                if (holder[0] != null) holder[0].dismiss();
                showActivitySet(activity, null, refresh);
            });
            body.addView(set);
        }
        ScrollView choices = new ScrollView(ui);
        choices.setVerticalScrollBarEnabled(true);
        choices.setScrollbarFadingEnabled(false);
        choices.addView(body);
        AlertDialog dialog = Theme.builder(ui)
            .setTitle("Add activity")
            .setView(choices)
            .setNegativeButton("Cancel", null)
            .create();
        holder[0] = dialog;
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(ignored -> Theme.chrome(dialog));
        dialog.show();
    }

    private static int liveNearbyPoiMax() {
        try {
            String snapshot = Control.mapPoiSnapshot();
            if (snapshot == null || snapshot.isEmpty()) return 0;
            AutoWalkDynamic.Stops stops = AutoWalkDynamic.parse(snapshot);
            if (stops == null || stops.points == null) return 0;
            return Math.min(AutoWalkPlanner.filter(stops.points).length, AutoWalkPlanner.MAX_STOPS);
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private static void editRouteStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        AutoRoutePreferences seed = new AutoRoutePreferences();
        if (!adding) {
            if (step.hasOptions()) seed.read(step.configProperties());
            else seed.maxRoutes = step.count;
        }
        AutoRouteStepDialog.show(activity, seed, updated -> {
            java.util.Properties props = new java.util.Properties();
            updated.write(props);
            String encoded = AutomationManagerPlan.encodeConfig(props);
            AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.ROUTE) : step;
            rows.saveStep(step, row.withCountAndConfig(updated.maxRoutes, encoded));
            saved.run();
        });
    }

    private static void editSniperStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        ShundoSniperPreferences seed = ShundoSniper.snapshotPreferences();
        if (!adding) {
            if (step.hasOptions()) seed.read(step.configProperties());
            else seed.targetShinies = step.count;
        }
        ShundoSniperStepDialog.show(activity, seed, updated -> {
            java.util.Properties props = new java.util.Properties();
            updated.write(props);
            String encoded = AutomationManagerPlan.encodeConfig(props);
            int count = Math.max(ShundoSniperPreferences.TARGET_MIN,
                Math.min(ShundoSniperPreferences.TARGET_MAX, updated.targetShinies));
            AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.SNIPER) : step;
            rows.saveStep(step, row.withCountAndConfig(count, encoded));
            saved.run();
        });
    }

    private static void editMaxStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        AutoMaxPreferences seed = AutoMax.preferences();
        if (!adding) {
            if (step.hasOptions()) seed.read(step.configProperties());
            seed.maxBattles = step.count;
        } else {
            seed.idleSkipSeconds = 60;
            seed.stopWhenOutOfMp = true;
        }
        AutoMaxDialog.showForStep(activity, seed, updated -> {
            java.util.Properties props = new java.util.Properties();
            updated.write(props);
            String encoded = AutomationManagerPlan.encodeConfig(props);
            AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.MAX) : step;
            rows.saveStep(step, row.withCountAndConfig(updated.maxBattles, encoded));
            saved.run();
        });
    }

    private static void editRocketStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        AutoRocketPreferences seed = AutoRocket.preferences();
        if (!adding) {
            if (step.hasOptions()) seed.read(step.configProperties());
            seed.maxBattles = step.count;
        } else {
            seed.idleSkipSeconds = 60;
        }
        AutoRocketDialog.showForStep(activity, seed, updated -> {
            java.util.Properties props = new java.util.Properties();
            updated.write(props);
            String encoded = AutomationManagerPlan.encodeConfig(props);
            AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.ROCKET) : step;
            rows.saveStep(step, row.withCountAndConfig(updated.maxBattles, encoded));
            saved.run();
        });
    }

    private static void editRaidStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        AutoRaidPreferences seed = AutoRaid.preferences();
        if (!adding) {
            if (step.hasOptions()) seed.read(step.configProperties());
            seed.maxRaids = step.count;
        } else {
            seed.idleSkipSeconds = 60;
            seed.returnToStart = true;
        }
        AutoRaidDialog.showForStep(activity, seed, updated -> {
            java.util.Properties props = new java.util.Properties();
            updated.write(props);
            String encoded = AutomationManagerPlan.encodeConfig(props);
            AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.RAID) : step;
            rows.saveStep(step, row.withCountAndConfig(updated.maxRaids, encoded));
            saved.run();
        });
    }

    private static void editGymStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        AutoGymPreferences draft = AutoGym.preferences();
        int initialCount = AutoGymPreferences.TARGET_DEFENDERS_DEFAULT;
        if (!adding) {
            initialCount = step.count;
            if (step.hasOptions()) draft.read(step.configProperties());
        }

        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int pad = AutomationDesign.dp(ui, 16);
        body.setPadding(pad, 0, pad, pad);

        CheckBox skipCoinCap = new CheckBox(ui);
        skipCoinCap.setText("Skip when earned coins ≥ 50");
        skipCoinCap.setChecked(draft.skipOnCoinCap);
        body.addView(skipCoinCap);

        CheckBox freeNeutralOnly = new CheckBox(ui);
        freeNeutralOnly.setText("Only place free spots and neutral gyms");
        freeNeutralOnly.setChecked(draft.freeNeutralOnly);
        body.addView(freeNeutralOnly);

        TextView p1Label = new TextView(ui);
        p1Label.setText("Free/neutral defender limit (P1, total active, 1–20; default 20):");
        body.addView(p1Label);

        EditText p1Count = new EditText(ui);
        p1Count.setContentDescription("Free/neutral defender limit");
        p1Count.setInputType(InputType.TYPE_CLASS_NUMBER);
        p1Count.setSingleLine(true);
        p1Count.setText(Integer.toString(draft.maxPlaceDefenders));
        body.addView(p1Count);

        TextView label = new TextView(ui);
        label.setText("Maintain defenders via battling (P2, total active, 1–20; default 5):");
        body.addView(label);

        EditText count = new EditText(ui);
        count.setContentDescription("Target defenders");
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        count.setSingleLine(true);
        count.setText(Integer.toString(initialCount));
        body.addView(count);

        Runnable syncEnabled = () -> {
            boolean onlyFree = freeNeutralOnly.isChecked();
            label.setAlpha(onlyFree ? 0.45f : 1f);
            count.setEnabled(!onlyFree);
            count.setAlpha(onlyFree ? 0.45f : 1f);
        };
        freeNeutralOnly.setOnCheckedChangeListener((v, on) -> syncEnabled.run());
        syncEnabled.run();

        Button more = new Button(ui);
        more.setAllCaps(false);
        more.setText("Auto Gym settings (radius, transport, tag)...");
        body.addView(more);

        AlertDialog dialog = Theme.builder(ui).setTitle(adding ? "Add Auto Gym" : "Auto Gym").setView(body)
            .setPositiveButton(adding ? "Add" : "Save", null).setNegativeButton("Cancel", null).create();
        more.setOnClickListener(v -> AutoGymDialog.show(activity));
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(view -> {
            Theme.style(body);
            Theme.chrome(dialog);
            syncEnabled.run();
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                int requestedP1;
                try { requestedP1 = Integer.parseInt(p1Count.getText().toString().trim()); }
                catch (NumberFormatException invalid) { requestedP1 = 0; }
                if (requestedP1 < AutoGymPreferences.MAX_PLACE_DEFENDERS_MIN
                        || requestedP1 > AutoGymPreferences.MAX_PLACE_DEFENDERS_MAX) {
                    p1Count.setError("Enter " + AutoGymPreferences.MAX_PLACE_DEFENDERS_MIN + "–"
                        + AutoGymPreferences.MAX_PLACE_DEFENDERS_MAX + " defenders.");
                    return;
                }
                int requested;
                try { requested = Integer.parseInt(count.getText().toString().trim()); }
                catch (NumberFormatException invalid) { requested = 0; }
                if (requested < AutoGymPreferences.TARGET_DEFENDERS_MIN
                        || requested > AutoGymPreferences.TARGET_DEFENDERS_MAX) {
                    count.setError("Enter " + AutoGymPreferences.TARGET_DEFENDERS_MIN + "–"
                        + AutoGymPreferences.TARGET_DEFENDERS_MAX + " defenders.");
                    return;
                }
                AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.GYM) : step;
                java.util.Properties cfg = row.configProperties();
                cfg.setProperty("autoGymMaxPlaceDefenders", String.valueOf(requestedP1));
                cfg.setProperty("autoGymSkipOnCoinCap", String.valueOf(skipCoinCap.isChecked()));
                cfg.setProperty("autoGymFreeNeutralOnly", String.valueOf(freeNeutralOnly.isChecked()));
                rows.saveStep(step, row.withCountAndConfig(requested, AutomationManagerPlan.encodeConfig(cfg)));
                saved.run();
                dialog.dismiss();
            });
        });
        dialog.show();
    }

    static void addStepBoostCheckboxes(Context ui, LinearLayout body, StepBoostPreferences draft) {
        TextView heading = new TextView(ui);
        heading.setText("Timed boosts (use once & keep walking until over)");
        heading.setTextSize(13f);
        heading.setTypeface(Theme.medium());
        heading.setPadding(0, AutomationDesign.dp(ui, 10), 0, AutomationDesign.dp(ui, 2));
        body.addView(heading);

        CheckBox daily = new CheckBox(ui);
        daily.setText("Daily Adventure Incense (if available)");
        daily.setChecked(draft.dailyIncense);
        daily.setOnCheckedChangeListener((v, on) -> draft.dailyIncense = on);
        body.addView(daily);

        CheckBox incense = new CheckBox(ui);
        incense.setText("Incense (normal — fallback if Daily unavailable)");
        incense.setChecked(draft.incense);
        incense.setOnCheckedChangeListener((v, on) -> draft.incense = on);
        body.addView(incense);

        CheckBox star = new CheckBox(ui);
        star.setText("Star Piece");
        star.setChecked(draft.starPiece);
        star.setOnCheckedChangeListener((v, on) -> draft.starPiece = on);
        body.addView(star);

        CheckBox egg = new CheckBox(ui);
        egg.setText("Lucky Egg");
        egg.setChecked(draft.luckyEgg);
        egg.setOnCheckedChangeListener((v, on) -> draft.luckyEgg = on);
        body.addView(egg);

        TextView note = SettingsUi.caption(ui,
            "Activates one of each checked item (never pops a second). Daily Adventure Incense runs first if available; "
            + "falls back to normal Incense (never both together). Continues walking different POIs/routes until active timers finish.");
        note.setTextColor(AutomationDesign.textMuted());
        body.addView(note);
    }

    private static void editWalkStep(Activity activity, ActivityRows rows, AutomationManagerPlan.Step step, Runnable saved) {
        boolean adding = step == null;
        int initialCount = 150;
        StepBoostPreferences boosts = new StepBoostPreferences();
        if (!adding) {
            initialCount = step.count;
            if (step.hasOptions()) boosts.read(step.configProperties());
        }

        int liveMax = liveNearbyPoiMax();
        Context ui = Theme.wrap(activity);
        LinearLayout body = column(ui);
        int pad = AutomationDesign.dp(ui, 16);
        body.setPadding(pad, 0, pad, pad);

        TextView label = new TextView(ui);
        label.setText(liveMax > 0
            ? "Number of POIs (nearby max: " + liveMax + ", limit " + AutoWalkPlanner.MAX_STOPS + ")"
            : "Number of POIs (1–" + AutoWalkPlanner.MAX_STOPS + "; default 150)");
        body.addView(label);

        EditText count = new EditText(ui);
        count.setContentDescription("Number of POIs");
        count.setInputType(InputType.TYPE_CLASS_NUMBER);
        count.setSingleLine(true);
        count.setText(Integer.toString(initialCount));
        body.addView(count);

        if (liveMax > 0) {
            Button useMax = new Button(ui);
            useMax.setAllCaps(false);
            useMax.setText("Use nearby max (" + liveMax + ")");
            useMax.setOnClickListener(v -> count.setText(Integer.toString(liveMax)));
            body.addView(useMax);
        }

        addStepBoostCheckboxes(ui, body, boosts);

        AlertDialog dialog = Theme.builder(ui).setTitle(adding ? "Add Auto-walk" : "Auto-walk").setView(body)
            .setPositiveButton(adding ? "Add" : "Save", null).setNegativeButton("Cancel", null).create();
        DialogLifecycle.bind(activity, dialog, null);
        dialog.setOnShowListener(view -> {
            Theme.style(body);
            Theme.chrome(dialog);
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(button -> {
                int requested;
                try { requested = Integer.parseInt(count.getText().toString().trim()); }
                catch (NumberFormatException invalid) { requested = 0; }
                if (requested < 1 || requested > AutoWalkPlanner.MAX_STOPS) {
                    count.setError("Enter 1–" + AutoWalkPlanner.MAX_STOPS + " POIs.");
                    return;
                }
                String encoded = "";
                if (boosts.any()) {
                    java.util.Properties props = new java.util.Properties();
                    boosts.write(props);
                    encoded = AutomationManagerPlan.encodeConfig(props);
                }
                AutomationManagerPlan.Step row = step == null ? AutomationManagerPlan.Step.create(AutomationManagerPlan.Kind.WALK) : step;
                rows.saveStep(step, row.withCountAndConfig(requested, encoded));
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
        List<AccountProfileStore.Profile> available = AutomationManagerMultiAccount.availableAccounts();
        if (available.isEmpty()) {
            Toast.makeText(ui, "Sign in to at least two accounts in Accounts first.", Toast.LENGTH_SHORT).show();
            return;
        }
        List<String> working = new ArrayList<>(AutomationManagerMultiAccount.selectedIds());
        Map<String, String> labels = new HashMap<>();
        for (AccountProfileStore.Profile p : available) {
            labels.put(p.id, (p.trainer != null && !p.trainer.isEmpty()) ? p.trainer : p.label);
        }

        LinearLayout container = column(ui);
        int pad = AutomationDesign.dp(ui, 12);
        container.setPadding(pad, 0, pad, pad);
        String current = AccountSwitcher.current();
        String currentLabel = labels.get(current);
        if (currentLabel != null && AccountProfiles.matchesAutomationIdentity(current)) {
            TextView signedIn = SettingsUi.caption(ui, currentLabel + " (current)");
            signedIn.setTypeface(Theme.medium());
            signedIn.setTextSize(14f);
            signedIn.setTextColor(AutomationDesign.teal());
            signedIn.setPadding(pad, pad / 2, pad, pad / 2);
            signedIn.setBackground(AutomationDesign.tealSoftBackground(ui, 8f));
            container.addView(signedIn);
        }
        TextView hint = SettingsUi.caption(ui, "Drag the handles to change rotation order.");
        hint.setPadding(0, pad, 0, pad / 2);
        container.addView(hint);
        ScrollView scroll = new ScrollView(ui);
        LinearLayout listView = column(ui);
        scroll.addView(listView);
        container.addView(scroll);

        final Runnable[] rebuild = new Runnable[1];
        rebuild[0] = () -> {
            listView.removeAllViews();
            for (int i = 0; i < working.size(); i++) {
                final String id = working.get(i);
                String label = labels.getOrDefault(id, id);
                LinearLayout row = row(ui);
                row.setGravity(Gravity.CENTER_VERTICAL);
                CheckBox cb = new CheckBox(ui);
                cb.setChecked(true);
                cb.setText((i + 1) + ". " + label);
                cb.setTextColor(AutomationDesign.textPrimary());
                cb.setOnCheckedChangeListener((b, checked) -> {
                    if (!checked) {
                        working.remove(id);
                        rebuild[0].run();
                    }
                });
                row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));

                if (working.size() > 1) {
                    TextView handle = new TextView(ui);
                    handle.setText("≡");
                    handle.setTextSize(20f);
                    handle.setGravity(Gravity.CENTER);
                    handle.setTextColor(AutomationDesign.teal());
                    handle.setContentDescription("Drag to reorder " + label + ", or tap to choose a position.");
                    int size = AutomationDesign.dp(ui, 44);
                    row.addView(handle, new LinearLayout.LayoutParams(size, size));
                    enableRowDrag(listView, id, label, row, handle, from -> {
                        int source = working.indexOf(from);
                        int target = working.indexOf(id);
                        if (source < 0 || target < 0) return;
                        working.add(target, working.remove(source));
                        // Keep the existing views attached until Android finishes dispatching the drop.
                        row.post(rebuild[0]);
                    }, () -> true);
                    handle.setOnClickListener(view -> chooseAccountPosition(ui, working, id, label, rebuild[0]));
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

    private static void chooseAccountPosition(Context ui, List<String> working, String id,
                                              String label, Runnable refresh) {
        String[] positions = new String[working.size()];
        for (int i = 0; i < positions.length; i++) positions[i] = "Position " + (i + 1);
        AlertDialog dialog = Theme.builder(ui).setTitle("Move " + label)
            .setSingleChoiceItems(positions, working.indexOf(id), (choice, target) -> {
                if (working.remove(id)) working.add(target, id);
                refresh.run();
                choice.dismiss();
            }).setNegativeButton("Cancel", null).show();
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
