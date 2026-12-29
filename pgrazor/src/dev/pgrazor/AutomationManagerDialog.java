package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.WindowManager;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import dev.pgrazor.AutomationEvaluator.Decision;
import dev.pgrazor.AutomationEvaluator.PresetSnapshot;
import dev.pgrazor.AutomationEvaluator.State;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Automation Manager settings, live plan controls, and activity editor.
 */
public final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    static boolean resumeSavedActivity() {
        if (AutomationManagerMultiAccount.resumeStoppedVisit()) return true;
        if (!AutomationManager.resumePending()) return false;
        Control.leaseMapPoi();
        AutomationManager.resumePlan(ManagerPois.current().points);
        return true;
    }

    /** Handles a start request whenever Multi-Account mode is enabled. */
    static boolean startMultiAccountIfEnabled(Context ui) {
        if (!AutomationManagerMultiAccount.enabled()) return false;
        try {
            AutomationManagerMultiAccount.start();
        } catch (IllegalStateException error) {
            android.widget.Toast.makeText(ui, error.getMessage(), android.widget.Toast.LENGTH_LONG).show();
        }
        return true;
    }

    /** Helper for a clean slider header: left label + optional range hint + right teal readout. */
    private static String randomizeRadiusLabel(int catchM, int spinM) {
        return "Roll a new radius per attempt (Catch "
            + AutomationManagerPreferences.formatAttemptRadius(catchM)
            + ", Spin "
            + AutomationManagerPreferences.formatAttemptRadius(spinM) + ")";
    }

    private static TextView[] sliderHeader(Context ui, LinearLayout parent, String title, String rangeHint, int topDp) {
        LinearLayout header = new LinearLayout(ui);
        header.setOrientation(LinearLayout.HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(Theme.dp(ui, 2), Theme.dp(ui, topDp), Theme.dp(ui, 2), Theme.dp(ui, 2));

        TextView label = new TextView(ui);
        label.setText(title);
        label.setTextSize(13f);
        label.setTypeface(Theme.medium());
        header.addView(label, new LinearLayout.LayoutParams(-2, -2));

        TextView hint = null;
        if (rangeHint != null && !rangeHint.isEmpty()) {
            hint = new TextView(ui);
            hint.setText("  " + rangeHint);
            hint.setTextSize(11f);
            header.addView(hint, new LinearLayout.LayoutParams(0, -2, 1f));
        } else {
            header.addView(new View(ui), new LinearLayout.LayoutParams(0, 1, 1f));
        }

        TextView value = new TextView(ui);
        value.setTextSize(12.5f);
        value.setTypeface(Theme.medium());
        header.addView(value, new LinearLayout.LayoutParams(-2, -2));

        parent.addView(header);
        return new TextView[]{label, value, hint};
    }

    /** Builds a live evaluator snapshot from current implemented state. */
    static State readEvaluatorState() {
        int vgpOpts = Control.vgpOptionsSetting();
        return new State(
            AutomationManager.active(),
            Cooldown.remaining() > 0,
            ShinyScanner.managed(),
            Control.vgpEnabled(),
            (vgpOpts & 1) != 0,
            (vgpOpts & 2) != 0,
            AutomationManager.traveling(),
            AutomationManager.awaitingPresetPois(),
            AutomationManager.currentActivity(),
            EzDailies.pending(EzDailies.ALL),
            AutomationManager.liveAction()
        );
    }

    static PresetSnapshot readPresetSnapshot() {
        return new PresetSnapshot(
            AutomationManager.savedAutoAreaCatchRadiusM(),
            AutomationManager.savedAutoAreaSpinRadiusM(),
            AutomationManager.pauseDuringCooldown(),
            AutomationManager.catchAndSpinWhileTraveling(),
            AutomationManager.activities()
        );
    }

    private static TextView headerChip(Context ui, String label, String description) {
        TextView chip = new TextView(ui);
        chip.setText(label);
        chip.setTextSize(12.5f);
        chip.setTypeface(Theme.medium());
        chip.setGravity(Gravity.CENTER);
        chip.setContentDescription(description);
        chip.setPadding(Theme.dp(ui, 9), Theme.dp(ui, 5), Theme.dp(ui, 9), Theme.dp(ui, 5));
        chip.setMinimumHeight(Theme.dp(ui, 32));
        chip.setMinimumWidth(Theme.dp(ui, 32));
        chip.setClickable(true);
        chip.setFocusable(true);
        return chip;
    }

    private static void showHelpDialog(Activity activity, Context ui) {
        String text = "How Automation Manager works\n\n"
            + "• Drag the ⋮⋮ handle on any activity to reorder it.\n"
            + "• Tap ⧉ to duplicate a step at the end of the list.\n"
            + "• Preset switching locks while a session is running.\n"
            + "• Global Settings apply to all activities unless a step overrides them.\n"
            + "• Tap the gear to configure a step. Each Shiny Scanner step pauses catch and spin while it runs.";
        AlertDialog help = new AlertDialog.Builder(ui)
            .setTitle("Automation Manager")
            .setMessage(text)
            .setPositiveButton("Got it", null)
            .create();
        DialogLifecycle.bind(activity, help, () -> {});
        help.show();
        Theme.chrome(help);
    }

    private static String buildPreviewLine(List<Step> steps, Decision decision) {
        if (steps.isEmpty()) {
            return decision.blockedBy.isEmpty()
                ? "Follows Global Settings  ·  Dry-run preview"
                : "Blocked by " + decision.blockedBy + "  ·  Preview";
        }
        int dailySteps = 0;
        int walkSteps = 0;
        int totalStops = 0;
        for (Step s : steps) {
            if (s.daily()) {
                dailySteps++;
            } else if (s.walk()) {
                walkSteps++;
                totalStops += s.count * s.routeCycles;
            }
        }
        StringBuilder sb = new StringBuilder();
        if (dailySteps > 0) sb.append(dailySteps).append(dailySteps == 1 ? " daily" : " dailies");
        if (walkSteps > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append("Auto-walk ").append(totalStops).append(" stops");
            if (walkSteps > 1) sb.append(" (").append(walkSteps).append(" steps)");
            int cycles = AutomationManager.planCycles();
            sb.append(" · ").append(cycles <= 0 ? "∞" : cycles + "× cycles");
        } else if (!steps.isEmpty()) {
            int cycles = AutomationManager.planCycles();
            if (sb.length() > 0) sb.append(" · ");
            sb.append(cycles <= 0 ? "∞" : cycles + "× cycles");
        }
        int otherSteps = steps.size() - dailySteps - walkSteps;
        if (otherSteps > 0) {
            if (sb.length() > 0) sb.append(" · ");
            sb.append(otherSteps == steps.size() ? otherSteps + " activities" : "+" + otherSteps + " activities");
        }
        if (!decision.blockedBy.isEmpty()) {
            sb.append(" · ").append(decision.blockedBy);
        }
        return sb.toString();
    }

    /**
     * Builds the 4 collapsible Inventory Items sub-cards (Lucky Egg, Star Piece, Incense, Daily
     * Adventure Incense) inside Global Settings. Returns a runnable that refreshes all readouts
     * and applies the current theme.
     */
    private static Runnable buildInventoryItemsSection(final Activity activity, final Context ui,
            final LinearLayout container, final Runnable[] refreshRef) {
        final AutomationManagerPreferences.BoostItem[] all = AutomationManagerPreferences.BoostItem.values();
        final List<Runnable> refreshers = new ArrayList<>();
        final android.content.SharedPreferences layout = ManagerRules.layout(ui);

        TextView[] status = new TextView[1];
        container.setShowDividers(LinearLayout.SHOW_DIVIDER_BEGINNING | LinearLayout.SHOW_DIVIDER_MIDDLE);
        container.setDividerDrawable(SettingsUi.hairline(ui));
        AutomationDesign.subRow(ui, container, "Item transfer rules", status, false, true,
            v -> SmartItemsDialog.show(activity, ui, refreshRef[0]));
        refreshers.add(() -> {
            SmartItems data = Control.inventory;
            status[0].setText(!data.enabled ? "Off" : data.smart ? "On" : "Fixed");
            status[0].setTextColor(data.enabled ? AutomationDesign.teal() : AutomationDesign.textMuted());
        });

        for (int idx = 0; idx < all.length; idx++) {
            final AutomationManagerPreferences.BoostItem item = all[idx];
            final String expandKey = "item/" + item.id;

            final LinearLayout card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            container.addView(card, clp);

            final LinearLayout head = new LinearLayout(ui);
            head.setOrientation(LinearLayout.HORIZONTAL);
            head.setGravity(Gravity.CENTER_VERTICAL);
            head.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 9), Theme.dp(ui, 10), Theme.dp(ui, 9));
            head.setMinimumHeight(Theme.dp(ui, 46));
            head.setClickable(true);
            head.setFocusable(true);
            card.addView(head);

            LinearLayout titleCol = new LinearLayout(ui);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            final TextView titleTv = new TextView(ui);
            titleTv.setText(item.label);
            titleTv.setTextSize(13f);
            titleTv.setTypeface(Theme.medium());
            titleTv.setIncludeFontPadding(false);
            titleCol.addView(titleTv);

            head.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

            final TextView pill = AutomationDesign.mutedPill(ui, "Off");
            LinearLayout.LayoutParams plp = new LinearLayout.LayoutParams(-2, -2);
            plp.leftMargin = Theme.dp(ui, 6);
            plp.rightMargin = Theme.dp(ui, 6);
            head.addView(pill, plp);

            final SettingsUi.Chevron chev = new SettingsUi.Chevron(ui);
            head.addView(chev, new LinearLayout.LayoutParams(Theme.dp(ui, 13), Theme.dp(ui, 13)));

            final LinearLayout body = new LinearLayout(ui);
            body.setOrientation(LinearLayout.VERTICAL);
            body.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 2), Theme.dp(ui, 10), Theme.dp(ui, 10));
            card.addView(body);

            // 1. Enable switch
            final android.widget.Switch enableSwitch = new android.widget.Switch(ui);
            enableSwitch.setText("Auto-use " + item.label);
            enableSwitch.setTextSize(12.5f);
            enableSwitch.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 6));
            body.addView(enableSwitch);

            // 2. When to use (multi-select conditions)
            final TextView[] condVal = new TextView[1];
            AutomationDesign.subRow(ui, body, "When to use", condVal, false, true, v -> {
                final int current = AutomationManager.boostConditions(item);
                final boolean[] checked = new boolean[AutomationManagerPreferences.BOOST_COND_FLAGS.length];
                for (int i = 0; i < checked.length; i++) {
                    checked[i] = (current & AutomationManagerPreferences.BOOST_COND_FLAGS[i]) != 0;
                }
                AlertDialog dlg = new AlertDialog.Builder(ui)
                    .setTitle(item.label + " · When to use")
                    .setMultiChoiceItems(AutomationManagerPreferences.BOOST_COND_LABELS, checked,
                        (d, which, isChecked) -> checked[which] = isChecked)
                    .setNeutralButton("Anytime active", (d, w) -> {
                        AutomationManager.setBoostConditions(item, 0);
                        if (refreshRef[0] != null) refreshRef[0].run();
                    })
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Save", (d, w) -> {
                        int mask = 0;
                        for (int i = 0; i < checked.length; i++) {
                            if (checked[i]) mask |= AutomationManagerPreferences.BOOST_COND_FLAGS[i];
                        }
                        AutomationManager.setBoostConditions(item, mask);
                        if (refreshRef[0] != null) refreshRef[0].run();
                    })
                    .create();
                DialogLifecycle.bind(activity, dlg, () -> {});
                dlg.show();
                Theme.chrome(dlg);
            });

            final TextView[] intVal = new TextView[1];
            final LinearLayout intRow = AutomationDesign.subRow(ui, body, "Use every", intVal, false, true,
                v -> promptBoostInterval(activity, ui, item.label + " · Use every",
                    AutomationManager.boostIntervalMin(item), n -> {
                        AutomationManager.setBoostIntervalMin(item, n);
                        if (refreshRef[0] != null) refreshRef[0].run();
                    }));
            if (!item.hasReserve) intRow.setVisibility(View.GONE);

            // 4. Reserve (bag items only: activates strictly when bag count > reserve)
            final TextView[] resVal = new TextView[1];
            if (item.hasReserve) {
                AutomationDesign.subRow(ui, body, "Reserve in bag", resVal, false, true, v -> {
                    SmartItemsDialog.reserve(activity, ui, item, refreshRef[0], () -> {
                    int cur = AutomationManager.boostReserve(item);
                    promptBoundedNumber(activity, ui, item.label + " · Reserve",
                        "Only use when you have MORE than this many in your bag (0 = use all, max " + AutomationManagerPreferences.BOOST_MAX_RESERVE + ").",
                        cur, 0, AutomationManagerPreferences.BOOST_MAX_RESERVE, n -> {
                            SmartItems copy = Control.inventory.copy();
                            copy.linked[item.ordinal()] = false;
                            Control.inventory = copy;
                            AutomationManager.setBoostReserve(item, n);
                            Control.saveSettings();
                            if (refreshRef[0] != null) refreshRef[0].run();
                        });
                    });
                });
            } else {
                AutomationDesign.subRow(ui, body, "Reserve", resVal, false, false, null);
                resVal[0].setText("1 free / day");
            }

            final CheckBox birdAutoBox = !item.hasReserve ? new CheckBox(ui) : null;
            final CheckBox continueIncenseBox = !item.hasReserve ? new CheckBox(ui) : null;
            if (!item.hasReserve) {
                birdAutoBox.setText("Auto-catch Galarian birds with Auto Throw");
                birdAutoBox.setTextSize(12f);
                body.addView(birdAutoBox);
                continueIncenseBox.setText("Continue walking / start a new route until Daily Adventure Incense ends");
                continueIncenseBox.setTextSize(12f);
                body.addView(continueIncenseBox);
            }

            final TextView noteTv = new TextView(ui);
            noteTv.setTextSize(11f);
            noteTv.setLineSpacing(Theme.dp(ui, 1.5f), 1.1f);
            noteTv.setPadding(Theme.dp(ui, 3), Theme.dp(ui, 7), Theme.dp(ui, 3), 0);
            body.addView(noteTv);

            final boolean[] syncing = {false};
            final Runnable paint = () -> {
                syncing[0] = true;
                boolean open = layout.getBoolean(expandKey, false);
                body.setVisibility(open ? View.VISIBLE : View.GONE);
                chev.open = open;
                chev.invalidate();

                boolean on = AutomationManager.boostEnabled(item);
                if (enableSwitch.isChecked() != on) enableSwitch.setChecked(on);
                Theme.styleSwitch(enableSwitch);
                enableSwitch.setTextColor(AutomationDesign.textPrimary());

                head.setBackground(SettingsUi.pressable(ui));
                titleTv.setTextColor(AutomationDesign.textPrimary());


                int condMask = AutomationManager.boostConditions(item);
                int intMin = AutomationManager.boostIntervalMin(item);
                int reserve = AutomationManager.boostReserve(item);
                condVal[0].setText(AutomationManagerPreferences.formatBoostConditions(condMask));
                condVal[0].setTextColor(AutomationDesign.teal());
                intVal[0].setText(AutomationManagerPreferences.formatBoostInterval(intMin));
                intVal[0].setTextColor(AutomationDesign.teal());
                if (item.hasReserve) {
                    resVal[0].setText(reserve == 0 ? "No reserve" : "Use if > " + reserve);
                    resVal[0].setTextColor(reserve == 0 ? AutomationDesign.textMuted() : AutomationDesign.teal());
                } else {
                    resVal[0].setTextColor(AutomationDesign.textMuted());
                }
                noteTv.setText(AutomationManagerPreferences.formatBoostRuleSummary(item, on, condMask, intMin, reserve));
                if (item.hasReserve && Control.inventory.linked[item.ordinal()]) {
                    int limit = AutomationManager.effectiveReserve(item);
                    resVal[0].setText(limit < 0 ? "Smart · paused" : "Smart · keep " + limit);
                    noteTv.setText(limit < 0 ? "Waiting for Smart Item Transfer and live bag data."
                        : AutomationManagerPreferences.formatBoostRuleSummary(item, on, condMask, intMin, limit));
                }
                if (!item.hasReserve) {
                    boolean birdOn = Control.incenseBirdAuto();
                    boolean contOn = AutomationManager.dailyIncenseContinueWalk();
                    if (birdAutoBox.isChecked() != birdOn) birdAutoBox.setChecked(birdOn);
                    if (continueIncenseBox.isChecked() != contOn) continueIncenseBox.setChecked(contOn);
                    birdAutoBox.setTextColor(AutomationDesign.textPrimary());
                    continueIncenseBox.setTextColor(AutomationDesign.textPrimary());
                    noteTv.setText("Once daily · shared with EZ Dailies"
                        + (contOn ? " · delays next activity until incense ends" : ""));
                }
                noteTv.setTextColor(on ? AutomationDesign.teal() : AutomationDesign.textMuted());


                pill.setText(on ? "On" : "Off");
                if (on) {
                    AutomationDesign.stylePill(ui, pill, AutomationDesign.teal(),
                        AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke());
                } else {
                    AutomationDesign.stylePill(ui, pill, AutomationDesign.textMuted(),
                        AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke());
                }
                syncing[0] = false;
            };

            head.setOnClickListener(v -> {
                layout.edit().putBoolean(expandKey, body.getVisibility() != View.VISIBLE).apply();
                paint.run();
            });
            if (!item.hasReserve) {
                birdAutoBox.setOnCheckedChangeListener((btn, checked) -> {
                    if (syncing[0]) return;
                    Control.setIncenseBirdAuto(checked);
                    paint.run();
                    if (refreshRef[0] != null) refreshRef[0].run();
                });
                continueIncenseBox.setOnCheckedChangeListener((btn, checked) -> {
                    if (syncing[0]) return;
                    AutomationManager.setDailyIncenseContinueWalk(checked);
                    paint.run();
                    if (refreshRef[0] != null) refreshRef[0].run();
                });
            }
            enableSwitch.setOnCheckedChangeListener((btn, checked) -> {
                if (syncing[0]) return;
                AutomationManager.setBoostEnabled(item, checked);
                paint.run();
                if (refreshRef[0] != null) refreshRef[0].run();
            });
            refreshers.add(paint);
        }

        return () -> {
            Control.requestItemCatalog();
            for (Runnable r : refreshers) r.run();
        };
    }

    private static Runnable buildMultiAccountSection(final Activity activity, final Context ui,
            final LinearLayout container, final Runnable[] refreshRef, final ManagerRules.Group sectionGroup) {
        final boolean[] syncing = {false};

        final LinearLayout syncWarning = AutomationDesign.amberBanner(ui,
            "Sync location is off. Tap to open Accounts and enable Sync location before running Multi-Account.");
        syncWarning.setClickable(true);
        syncWarning.setFocusable(true);
        syncWarning.setOnClickListener(v -> AccountsDialog.show(activity));
        LinearLayout.LayoutParams swLp = new LinearLayout.LayoutParams(-1, -2);
        swLp.bottomMargin = Theme.dp(ui, 8);
        container.addView(syncWarning, swLp);

        final TextView orderEyebrow = AutomationDesign.eyebrow(ui, "Participating accounts (execution order)");
        LinearLayout.LayoutParams oeLp = new LinearLayout.LayoutParams(-1, -2);
        oeLp.topMargin = Theme.dp(ui, 2);
        oeLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(orderEyebrow, oeLp);

        final TextView orderHint = new TextView(ui);
        orderHint.setText("Runs the full Activities queue on each checked account in order, then switches back to the first profile.");
        orderHint.setTextSize(11.5f);
        orderHint.setPadding(Theme.dp(ui, 2), 0, Theme.dp(ui, 2), Theme.dp(ui, 6));
        container.addView(orderHint);

        final LinearLayout accountList = new LinearLayout(ui);
        accountList.setOrientation(LinearLayout.VERTICAL);
        container.addView(accountList, new LinearLayout.LayoutParams(-1, -2));

        final TextView cooldownEyebrow = AutomationDesign.eyebrow(ui, "On cooldown");
        LinearLayout.LayoutParams ceLp = new LinearLayout.LayoutParams(-1, -2);
        ceLp.topMargin = Theme.dp(ui, 10);
        ceLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(cooldownEyebrow, ceLp);

        final String[] cooldownLabels = {"Wait", "Skip"};
        int curCd = AutomationManagerMultiAccount.cooldownMode() == AutomationManagerMultiAccount.COOLDOWN_SKIP ? 1 : 0;
        final LinearLayout cooldownSeg = AutomationDesign.segmentedControl(ui, cooldownLabels, curCd, idx -> {
            if (syncing[0] || AutomationManagerMultiAccount.running()) return;
            AutomationManagerMultiAccount.setCooldownMode(idx == 1
                ? AutomationManagerMultiAccount.COOLDOWN_SKIP
                : AutomationManagerMultiAccount.COOLDOWN_WAIT);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        container.addView(cooldownSeg, new LinearLayout.LayoutParams(-1, -2));

        final CheckBox requireFinite = new CheckBox(ui);
        requireFinite.setText("Require finite plan cycles (≥ 1)");
        requireFinite.setTextSize(12.5f);
        requireFinite.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        container.addView(requireFinite);

        final TextView finiteHint = new TextView(ui);
        finiteHint.setText("When off, an unlimited plan uses Play time per account if set, or runs one plan cycle.");
        finiteHint.setTextSize(11f);
        finiteHint.setPadding(Theme.dp(ui, 8), 0, Theme.dp(ui, 4), Theme.dp(ui, 6));
        container.addView(finiteHint);

        requireFinite.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AutomationManagerMultiAccount.setRequireFiniteCycles(checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });

        final CheckBox syncAm = new CheckBox(ui);
        syncAm.setText("Sync AM settings for all accounts");
        syncAm.setTextSize(12.5f);
        syncAm.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 2));
        container.addView(syncAm);

        final TextView syncAmHint = new TextView(ui);
        syncAmHint.setText("Shares AM settings, Activities queue, and custom presets from the main account even when full Global settings is off.");
        syncAmHint.setTextSize(11f);
        syncAmHint.setPadding(Theme.dp(ui, 8), 0, Theme.dp(ui, 4), Theme.dp(ui, 6));
        container.addView(syncAmHint);

        syncAm.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AccountProfiles.setGlobalAm(checked, () -> {
                if (refreshRef[0] != null) refreshRef[0].run();
            });
        });

        final TextView rotEyebrow = AutomationDesign.eyebrow(ui, "Rotation cycles");
        LinearLayout.LayoutParams rotLp = new LinearLayout.LayoutParams(-1, -2);
        rotLp.topMargin = Theme.dp(ui, 8);
        rotLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(rotEyebrow, rotLp);
        final int[] rotValues = {1, 2, 3, 0};
        final String[] rotLabels = {"1", "2", "3", "∞"};
        final LinearLayout rotSeg = AutomationDesign.segmentedControl(ui, rotLabels, 0, idx -> {
            if (syncing[0] || AutomationManagerMultiAccount.running()) return;
            AutomationManagerMultiAccount.setRotationCycles(rotValues[idx]);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        container.addView(rotSeg, new LinearLayout.LayoutParams(-1, -2));

        final TextView playEyebrow = AutomationDesign.eyebrow(ui, "Play time per account");
        LinearLayout.LayoutParams playLp = new LinearLayout.LayoutParams(-1, -2);
        playLp.topMargin = Theme.dp(ui, 8);
        playLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(playEyebrow, playLp);
        final int[] playValues = {0, 30, 45, 60, 90};
        final String[] playLabels = {"Off", "30m", "45m", "60m", "90m"};
        final LinearLayout playSeg = AutomationDesign.segmentedControl(ui, playLabels, 0, idx -> {
            if (syncing[0] || AutomationManagerMultiAccount.running()) return;
            AutomationManagerMultiAccount.setPlayMinutesPerAccount(playValues[idx]);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        container.addView(playSeg, new LinearLayout.LayoutParams(-1, -2));
        final TextView[] customPlayValue = new TextView[1];
        final LinearLayout customPlay = AutomationDesign.subRow(ui, container, "Custom play time…",
            customPlayValue, false, false, v -> {
                if (AutomationManagerMultiAccount.running()) return;
                int max = AutomationManagerMultiAccount.MAX_PLAY_MINUTES;
                promptBoundedNumber(activity, ui, "Play time per account", "Enter 1–" + max + " minutes.",
                    Math.max(1, AutomationManagerMultiAccount.playMinutesPerAccount()), 1, max, minutes -> {
                        if (AutomationManagerMultiAccount.running()) return;
                        AutomationManagerMultiAccount.setPlayMinutesPerAccount(minutes);
                        if (refreshRef[0] != null) refreshRef[0].run();
                    });
            });
        final TextView playHint = new TextView(ui);
        playHint.setText("Paused time and restart downtime do not use play time. Switching waits for the current activity to finish.");
        playHint.setTextSize(11f);
        playHint.setPadding(Theme.dp(ui, 8), Theme.dp(ui, 4), Theme.dp(ui, 4), 0);
        container.addView(playHint);

        final TextView wdEyebrow = AutomationDesign.eyebrow(ui, "Watchdog per account");
        LinearLayout.LayoutParams wdLp = new LinearLayout.LayoutParams(-1, -2);
        wdLp.topMargin = Theme.dp(ui, 8);
        wdLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(wdEyebrow, wdLp);
        final int[] wdValues = {0, 30, 45, 60, 90};
        final String[] wdLabels = {"Off", "30m", "45m", "60m", "90m"};
        final LinearLayout wdSeg = AutomationDesign.segmentedControl(ui, wdLabels, 0, idx -> {
            if (syncing[0] || AutomationManagerMultiAccount.running()) return;
            AutomationManagerMultiAccount.setMaxMinutesPerAccount(wdValues[idx]);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        container.addView(wdSeg, new LinearLayout.LayoutParams(-1, -2));
        final TextView wdHint = new TextView(ui);
        wdHint.setText("Optional active-play limit. Timed visits get their full play time and 30 minutes to finish the activity, or longer if the watchdog is set higher.");
        wdHint.setTextSize(11f);
        wdHint.setPadding(Theme.dp(ui, 8), Theme.dp(ui, 4), Theme.dp(ui, 4), 0);
        container.addView(wdHint);

        final TextView cbEyebrow = AutomationDesign.eyebrow(ui, "Circuit breaker (consecutive failures)");
        LinearLayout.LayoutParams cbLp = new LinearLayout.LayoutParams(-1, -2);
        cbLp.topMargin = Theme.dp(ui, 8);
        cbLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(cbEyebrow, cbLp);
        final int[] cbValues = {0, 2, 3, 5};
        final String[] cbLabels = {"Off", "2", "3", "5"};
        final LinearLayout cbSeg = AutomationDesign.segmentedControl(ui, cbLabels, 2, idx -> {
            if (syncing[0] || AutomationManagerMultiAccount.running()) return;
            AutomationManagerMultiAccount.setMaxConsecutiveFailures(cbValues[idx]);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        container.addView(cbSeg, new LinearLayout.LayoutParams(-1, -2));

        final TextView statusTv = new TextView(ui);
        statusTv.setTextSize(11.5f);
        statusTv.setPadding(Theme.dp(ui, 8), Theme.dp(ui, 6), Theme.dp(ui, 8), Theme.dp(ui, 6));
        statusTv.setBackground(AutomationDesign.card(ui, AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 8f));
        LinearLayout.LayoutParams stLp = new LinearLayout.LayoutParams(-1, -2);
        stLp.topMargin = Theme.dp(ui, 6);
        container.addView(statusTv, stLp);

        final Button stopBtn = new Button(ui);
        stopBtn.setAllCaps(false);
        stopBtn.setText("Stop Multi-Account run");
        stopBtn.setTextSize(12.5f);
        stopBtn.setTypeface(Theme.medium());
        stopBtn.setStateListAnimator(null);
        stopBtn.setElevation(0);
        stopBtn.setTextColor(Color.WHITE);
        stopBtn.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, true)));
        stopBtn.setOnClickListener(v -> {
            AutomationManagerMultiAccount.stop();
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        LinearLayout.LayoutParams stopLp = new LinearLayout.LayoutParams(-1, Theme.dp(ui, 38));
        stopLp.topMargin = Theme.dp(ui, 6);
        container.addView(stopBtn, stopLp);

        final TextView[] logVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "View switch log", logVal, false, true, v -> {
            List<String> lines = AutomationManagerMultiAccount.debugLog();
            String body = lines.isEmpty() ? "No switch lifecycle events recorded yet." : TextUtils.join("\n", lines);
            AlertDialog dlg = new AlertDialog.Builder(ui)
                .setTitle("Multi-Account switch log")
                .setMessage(body)
                .setNeutralButton("Clear", (d, w) -> {
                    AutomationManagerMultiAccount.clearDebugLog();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Copy", (d, w) -> {
                    android.content.ClipboardManager cm =
                        (android.content.ClipboardManager) ui.getSystemService(Context.CLIPBOARD_SERVICE);
                    if (cm != null) cm.setPrimaryClip(android.content.ClipData.newPlainText("PGRazor Multi-Account Log", body));
                    android.widget.Toast.makeText(ui, "Copied switch log.", android.widget.Toast.LENGTH_SHORT).show();
                })
                .setPositiveButton("Close", null)
                .create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.show();
            Theme.chrome(dlg);
        });

        final String[] lastKey = {""};
        final Runnable rebuildList = () -> {
            accountList.removeAllViews();
            boolean locked = AutomationManagerMultiAccount.running() || AutomationManager.active();
            List<String> selected = AutomationManagerMultiAccount.selectedIds();
            List<AccountProfileStore.Profile> profiles = AutomationManagerMultiAccount.orderedProfiles();
            String cur = AccountSwitcher.current();
            if (profiles.isEmpty()) {
                TextView empty = new TextView(ui);
                empty.setText("No saved accounts available. Open Accounts to add profiles.");
                empty.setTextSize(12f);
                empty.setTextColor(AutomationDesign.textMuted());
                empty.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 6));
                accountList.addView(empty);
                return;
            }
            for (AccountProfileStore.Profile p : profiles) {
                final int selPos = selected.indexOf(p.id);
                final boolean checked = selPos >= 0;
                final boolean usable = p.id.equals(cur) || AccountSwitcher.usable(p.id);
                String name = p.trainer != null && !p.trainer.isEmpty() ? p.trainer : p.label;
                if (p.id.equals(cur)) name += " (current)";
                if (checked && selPos == 0) name += " · 1st / return";
                else if (!usable) name += " · sign in once first";

                LinearLayout row = new LinearLayout(ui);
                row.setOrientation(LinearLayout.HORIZONTAL);
                row.setGravity(Gravity.CENTER_VERTICAL);
                row.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4));
                row.setBackground(AutomationDesign.card(ui,
                    checked ? AutomationDesign.tealSoft() : AutomationDesign.tier1Card(),
                    checked ? AutomationDesign.tealSoftStroke() : AutomationDesign.tier2Stroke(), 8f));
                LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                rlp.bottomMargin = Theme.dp(ui, 4);

                CheckBox cb = new CheckBox(ui);
                cb.setText(name);
                cb.setTextSize(12.5f);
                cb.setTextColor(usable ? AutomationDesign.textPrimary() : AutomationDesign.textMuted());
                cb.setChecked(checked);
                cb.setEnabled(!locked && (usable || checked));
                cb.setOnCheckedChangeListener((b, isChecked) -> {
                    if (syncing[0]) return;
                    AutomationManagerMultiAccount.toggleSelected(p.id, isChecked);
                    lastKey[0] = "";
                    if (refreshRef[0] != null) refreshRef[0].run();
                });
                row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));

                if (checked) {
                    Button up = new Button(ui);
                    up.setAllCaps(false);
                    up.setText("↑");
                    up.setTextSize(13f);
                    up.setMinWidth(0);
                    up.setMinimumWidth(0);
                    up.setPadding(0, 0, 0, 0);
                    up.setStateListAnimator(null);
                    up.setEnabled(!locked && selPos > 0);
                    up.setAlpha(up.isEnabled() ? 1f : 0.35f);
                    up.setTextColor(AutomationDesign.textPrimary());
                    up.setBackground(SettingsUi.ripple(AutomationDesign.card(ui, AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 6f)));
                    up.setOnClickListener(v -> {
                        if (AutomationManagerMultiAccount.moveSelected(selPos, selPos - 1)) {
                            lastKey[0] = "";
                            if (refreshRef[0] != null) refreshRef[0].run();
                        }
                    });
                    LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(Theme.dp(ui, 32), Theme.dp(ui, 30));
                    ulp.rightMargin = Theme.dp(ui, 4);
                    row.addView(up, ulp);

                    Button down = new Button(ui);
                    down.setAllCaps(false);
                    down.setText("↓");
                    down.setTextSize(13f);
                    down.setMinWidth(0);
                    down.setMinimumWidth(0);
                    down.setPadding(0, 0, 0, 0);
                    down.setStateListAnimator(null);
                    down.setEnabled(!locked && selPos < selected.size() - 1);
                    down.setAlpha(down.isEnabled() ? 1f : 0.35f);
                    down.setTextColor(AutomationDesign.textPrimary());
                    down.setBackground(SettingsUi.ripple(AutomationDesign.card(ui, AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 6f)));
                    down.setOnClickListener(v -> {
                        if (AutomationManagerMultiAccount.moveSelected(selPos, selPos + 1)) {
                            lastKey[0] = "";
                            if (refreshRef[0] != null) refreshRef[0].run();
                        }
                    });
                    row.addView(down, new LinearLayout.LayoutParams(Theme.dp(ui, 32), Theme.dp(ui, 30)));
                }
                accountList.addView(row, rlp);
            }
        };

        return () -> {
            syncing[0] = true;
            try {
                boolean multiOn = AutomationManagerMultiAccount.enabled();
                boolean multiRunning = AutomationManagerMultiAccount.running();
                if (sectionGroup.headerToggle != null) {
                    if (sectionGroup.headerToggle.isChecked() != multiOn) sectionGroup.headerToggle.setChecked(multiOn);
                    sectionGroup.headerToggle.setEnabled(!multiRunning);
                }
                syncWarning.setVisibility(AccountProfiles.globalLocation() ? View.GONE : View.VISIBLE);
                orderEyebrow.setTextColor(AutomationDesign.textEyebrow());
                orderHint.setTextColor(AutomationDesign.textMuted());
                cooldownEyebrow.setTextColor(AutomationDesign.textEyebrow());
                requireFinite.setChecked(AutomationManagerMultiAccount.requireFiniteCycles());
                requireFinite.setEnabled(!multiRunning);
                requireFinite.setTextColor(AutomationDesign.textPrimary());
                finiteHint.setTextColor(AutomationDesign.textMuted());

                boolean amSynced = AccountProfiles.globalSettings() || AccountProfiles.globalAm();
                syncAm.setChecked(amSynced);
                syncAm.setEnabled(!multiRunning && !AccountProfiles.globalSettings());
                syncAm.setTextColor(AutomationDesign.textPrimary());
                syncAmHint.setText(AccountProfiles.globalSettings()
                    ? "Full Global settings is on, so all accounts already share AM settings and presets."
                    : "Shares AM settings, Activities queue, and custom presets from the main account even when full Global settings is off.");
                syncAmHint.setTextColor(AutomationDesign.textMuted());

                rotEyebrow.setTextColor(AutomationDesign.textEyebrow());
                int curRot = AutomationManagerMultiAccount.rotationCycles();
                int rotSel = 0;
                for (int i = 0; i < rotValues.length; i++) if (rotValues[i] == curRot) rotSel = i;
                for (int i = 0; i < rotSeg.getChildCount(); i++) {
                    TextView tv = (TextView) rotSeg.getChildAt(i);
                    boolean active = i == rotSel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                playEyebrow.setTextColor(AutomationDesign.textEyebrow());
                playHint.setTextColor(AutomationDesign.textMuted());
                int curPlay = AutomationManagerMultiAccount.playMinutesPerAccount();
                customPlay.setEnabled(!multiRunning);
                customPlayValue[0].setText(curPlay == 0 ? "Off" : curPlay + " min");
                for (int i = 0; i < playSeg.getChildCount(); i++) {
                    TextView tv = (TextView) playSeg.getChildAt(i);
                    boolean active = playValues[i] == curPlay;
                    tv.setEnabled(!multiRunning);
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                wdEyebrow.setTextColor(AutomationDesign.textEyebrow());
                int curWd = AutomationManagerMultiAccount.maxMinutesPerAccount();
                int wdSel = 3;
                for (int i = 0; i < wdValues.length; i++) if (wdValues[i] == curWd) wdSel = i;
                for (int i = 0; i < wdSeg.getChildCount(); i++) {
                    TextView tv = (TextView) wdSeg.getChildAt(i);
                    boolean active = i == wdSel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                cbEyebrow.setTextColor(AutomationDesign.textEyebrow());
                int curCb = AutomationManagerMultiAccount.maxConsecutiveFailures();
                int cbSel = 2;
                for (int i = 0; i < cbValues.length; i++) if (cbValues[i] == curCb) cbSel = i;
                for (int i = 0; i < cbSeg.getChildCount(); i++) {
                    TextView tv = (TextView) cbSeg.getChildAt(i);
                    boolean active = i == cbSel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                int cdSel = AutomationManagerMultiAccount.cooldownMode() == AutomationManagerMultiAccount.COOLDOWN_SKIP ? 1 : 0;
                cooldownSeg.setTag(cdSel);
                for (int i = 0; i < cooldownSeg.getChildCount(); i++) {
                    TextView tv = (TextView) cooldownSeg.getChildAt(i);
                    boolean active = i == cdSel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                String statusText = AutomationManagerMultiAccount.status();
                statusTv.setVisibility(statusText.isEmpty() ? View.GONE : View.VISIBLE);
                statusTv.setText(statusText);
                statusTv.setTextColor(multiRunning ? AutomationDesign.teal() : AutomationDesign.textMuted());
                stopBtn.setVisibility(multiRunning ? View.VISIBLE : View.GONE);

                int logCount = AutomationManagerMultiAccount.debugLog().size();
                logVal[0].setText(logCount == 0 ? "Empty" : logCount + " events");
                logVal[0].setTextColor(logCount == 0 ? AutomationDesign.textMuted() : AutomationDesign.teal());

                sectionGroup.update(AutomationManagerMultiAccount.summaryLine(),
                    !AccountProfiles.globalLocation() && multiOn,
                    !multiOn && !multiRunning);

                StringBuilder key = new StringBuilder();
                key.append(multiRunning).append('|').append(AutomationManager.active()).append('|')
                    .append(AccountSwitcher.current()).append('|');
                for (AccountProfileStore.Profile p : AutomationManagerMultiAccount.orderedProfiles()) {
                    key.append(p.id).append(':').append(p.trainer).append(':').append(p.bound()).append(',');
                }
                key.append('|').append(TextUtils.join(",", AutomationManagerMultiAccount.selectedIds()));
                if (!key.toString().equals(lastKey[0])) {
                    lastKey[0] = key.toString();
                    rebuildList.run();
                }
            } finally {
                syncing[0] = false;
            }
        };
    }

    private static Runnable buildAmFloatingBarSection(final Activity activity, final Context ui,
            final LinearLayout container, final Runnable[] refreshRef) {
        final boolean[] syncing = {false};
        final Runnable notify = () -> {
            Control.refreshOverlays();
            if (refreshRef[0] != null) refreshRef[0].run();
        };

        final CheckBox showBar = new CheckBox(ui);
        showBar.setText("Show AM floating bar on screen");
        showBar.setTextSize(12.5f);
        showBar.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 3));
        container.addView(showBar);

        final CheckBox startExpanded = new CheckBox(ui);
        startExpanded.setText("Expand bar (show controls & status)");
        startExpanded.setTextSize(12.5f);
        startExpanded.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 2), 0, Theme.dp(ui, 3));
        container.addView(startExpanded);

        final CheckBox showShortcuts = new CheckBox(ui);
        showShortcuts.setText("Show shortcut icon strip");
        showShortcuts.setTextSize(12.5f);
        showShortcuts.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 2), 0, Theme.dp(ui, 3));
        container.addView(showShortcuts);

        final TextView cornerEyebrow = AutomationDesign.eyebrow(ui, "Default bar placement");
        LinearLayout.LayoutParams cornerLblLp = new LinearLayout.LayoutParams(-1, -2);
        cornerLblLp.topMargin = Theme.dp(ui, 8);
        cornerLblLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(cornerEyebrow, cornerLblLp);

        final String[] cornerLabels = {"Top left", "Top right", "Bottom left", "Bottom right"};
        final int[] cornerValues = {
            AutomationManagerPreferences.AM_BAR_CORNER_TOP_LEFT,
            AutomationManagerPreferences.AM_BAR_CORNER_TOP_RIGHT,
            AutomationManagerPreferences.AM_BAR_CORNER_BOTTOM_LEFT,
            AutomationManagerPreferences.AM_BAR_CORNER_BOTTOM_RIGHT
        };
        int curCornerIdx = 0;
        int curCorner = AutomationManager.amBarCorner();
        for (int i = 0; i < cornerValues.length; i++) if (cornerValues[i] == curCorner) curCornerIdx = i;
        final LinearLayout cornerSeg = AutomationDesign.segmentedControl(ui, cornerLabels, curCornerIdx, idx -> {
            if (syncing[0]) return;
            AutomationManager.setAmBarCorner(cornerValues[idx]);
            Control.resetAmBarPosition();
            notify.run();
        });
        container.addView(cornerSeg, new LinearLayout.LayoutParams(-1, -2));

        final CheckBox autoResume = new CheckBox(ui);
        autoResume.setText("Auto-resume previous task");
        autoResume.setTextSize(12.5f);
        autoResume.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 2), 0, Theme.dp(ui, 2));
        container.addView(autoResume);

        final TextView resumeHint = new TextView(ui);
        resumeHint.setText("Automatically resumes an interrupted AM task while the app stays open. After reopening the app, tap Play to resume a saved task.");
        resumeHint.setTextSize(11f);
        resumeHint.setPadding(Theme.dp(ui, 8), 0, Theme.dp(ui, 6), Theme.dp(ui, 6));
        resumeHint.setLineSpacing(Theme.dp(ui, 1.5f), 1.05f);
        container.addView(resumeHint);

        final TextView[] scaleHeader = sliderHeader(ui, container, "Bar size",
            AutomationManagerPreferences.AM_BAR_SCALE_MIN + "–" + AutomationManagerPreferences.AM_BAR_SCALE_MAX + "%", 6);
        final SeekBar scaleSlider = new SeekBar(ui);
        scaleSlider.setContentDescription("AM floating bar scale");
        scaleSlider.setMax((AutomationManagerPreferences.AM_BAR_SCALE_MAX
            - AutomationManagerPreferences.AM_BAR_SCALE_MIN) / AutomationManagerPreferences.AM_BAR_SCALE_STEP);
        container.addView(scaleSlider);

        final TextView amoledEyebrow = AutomationDesign.eyebrow(ui, "AMOLED quick-button mode");
        LinearLayout.LayoutParams amoledLblLp = new LinearLayout.LayoutParams(-1, -2);
        amoledLblLp.topMargin = Theme.dp(ui, 10);
        amoledLblLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(amoledEyebrow, amoledLblLp);

        final String[] amoledLabels = {"Minimal", "2D Map", "Ask"};
        final int[] amoledValues = {
            AutomationManagerPreferences.AM_BAR_AMOLED_MINIMAL,
            AutomationManagerPreferences.AM_BAR_AMOLED_MAP,
            AutomationManagerPreferences.AM_BAR_AMOLED_ASK
        };
        int curAmoledIdx = 0;
        int curAmoledMode = AutomationManager.amBarAmoledMode();
        for (int i = 0; i < amoledValues.length; i++) if (amoledValues[i] == curAmoledMode) curAmoledIdx = i;
        final LinearLayout amoledSeg = AutomationDesign.segmentedControl(ui, amoledLabels, curAmoledIdx, idx -> {
            if (syncing[0]) return;
            AutomationManager.setAmBarAmoledMode(amoledValues[idx]);
            notify.run();
        });
        container.addView(amoledSeg, new LinearLayout.LayoutParams(-1, -2));

        final TextView iconsEyebrow = AutomationDesign.eyebrow(ui, "Bottom strip icons (show / reorder)");
        LinearLayout.LayoutParams iconsLblLp = new LinearLayout.LayoutParams(-1, -2);
        iconsLblLp.topMargin = Theme.dp(ui, 12);
        iconsLblLp.bottomMargin = Theme.dp(ui, 4);
        container.addView(iconsEyebrow, iconsLblLp);

        final LinearLayout iconsList = new LinearLayout(ui);
        iconsList.setOrientation(LinearLayout.VERTICAL);
        container.addView(iconsList, new LinearLayout.LayoutParams(-1, -2));

        final TextView resetBtn = new TextView(ui);
        resetBtn.setText("Reset floating bar defaults");
        resetBtn.setTextSize(12.5f);
        resetBtn.setTypeface(Theme.medium());
        resetBtn.setGravity(Gravity.CENTER);
        resetBtn.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 9), Theme.dp(ui, 10), Theme.dp(ui, 9));
        resetBtn.setClickable(true);
        resetBtn.setFocusable(true);
        LinearLayout.LayoutParams resetLp = new LinearLayout.LayoutParams(-1, -2);
        resetLp.topMargin = Theme.dp(ui, 8);
        container.addView(resetBtn, resetLp);

        final String[] lastOrderKey = {""};
        final Runnable rebuildIcons = new Runnable() {
            @Override public void run() {
                List<AutomationManagerPreferences.BarIcon> order = AutomationManager.barIconOrder();
                iconsList.removeAllViews();
                for (int i = 0; i < order.size(); i++) {
                    final int pos = i;
                    final AutomationManagerPreferences.BarIcon icon = order.get(i);
                    LinearLayout row = new LinearLayout(ui);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    row.setGravity(Gravity.CENTER_VERTICAL);
                    row.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4));
                    row.setBackground(AutomationDesign.card(ui, AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 8f));
                    LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
                    rlp.bottomMargin = Theme.dp(ui, 4);

                    LinearLayout badge = new LinearLayout(ui);
                    badge.setGravity(Gravity.CENTER);
                    badge.setBackground(SettingsUi.accentPill(ui));
                    AmFloatingBar.GlyphView glyph = new AmFloatingBar.GlyphView(ui, AmFloatingBar.GlyphView.glyphForIcon(icon));
                    glyph.setTint(AutomationDesign.teal());
                    badge.addView(glyph, new LinearLayout.LayoutParams(Theme.dp(ui, 16), Theme.dp(ui, 16)));
                    LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Theme.dp(ui, 28), Theme.dp(ui, 28));
                    blp.rightMargin = Theme.dp(ui, 8);
                    row.addView(badge, blp);

                    CheckBox cb = new CheckBox(ui);
                    cb.setText(icon.label);
                    cb.setTextSize(12.5f);
                    cb.setTextColor(AutomationDesign.textPrimary());
                    cb.setChecked(AutomationManager.barIconEnabled(icon));
                    cb.setOnCheckedChangeListener((b, checked) -> {
                        if (syncing[0]) return;
                        AutomationManager.setBarIconEnabled(icon, checked);
                        notify.run();
                    });
                    row.addView(cb, new LinearLayout.LayoutParams(0, -2, 1f));

                    Button up = new Button(ui);
                    up.setAllCaps(false);
                    up.setText("↑");
                    up.setTextSize(13f);
                    up.setMinWidth(0);
                    up.setMinimumWidth(0);
                    up.setPadding(0, 0, 0, 0);
                    up.setStateListAnimator(null);
                    up.setEnabled(pos > 0);
                    up.setAlpha(pos > 0 ? 1f : 0.35f);
                    up.setTextColor(AutomationDesign.textPrimary());
                    up.setBackground(SettingsUi.ripple(AutomationDesign.card(ui, AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 6f)));
                    up.setOnClickListener(v -> {
                        if (AutomationManager.moveBarIcon(pos, pos - 1)) {
                            lastOrderKey[0] = "";
                            notify.run();
                        }
                    });
                    LinearLayout.LayoutParams ulp = new LinearLayout.LayoutParams(Theme.dp(ui, 32), Theme.dp(ui, 30));
                    ulp.rightMargin = Theme.dp(ui, 4);
                    row.addView(up, ulp);

                    Button down = new Button(ui);
                    down.setAllCaps(false);
                    down.setText("↓");
                    down.setTextSize(13f);
                    down.setMinWidth(0);
                    down.setMinimumWidth(0);
                    down.setPadding(0, 0, 0, 0);
                    down.setStateListAnimator(null);
                    down.setEnabled(pos < order.size() - 1);
                    down.setAlpha(pos < order.size() - 1 ? 1f : 0.35f);
                    down.setTextColor(AutomationDesign.textPrimary());
                    down.setBackground(SettingsUi.ripple(AutomationDesign.card(ui, AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 6f)));
                    down.setOnClickListener(v -> {
                        if (AutomationManager.moveBarIcon(pos, pos + 1)) {
                            lastOrderKey[0] = "";
                            notify.run();
                        }
                    });
                    row.addView(down, new LinearLayout.LayoutParams(Theme.dp(ui, 32), Theme.dp(ui, 30)));
                    iconsList.addView(row, rlp);
                }
            }
        };

        showBar.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setShowActionButton(checked);
            notify.run();
        });
        startExpanded.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAmBarExpanded(checked);
            notify.run();
        });
        showShortcuts.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAmBarShowShortcuts(checked);
            notify.run();
        });
        autoResume.setOnCheckedChangeListener((b, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAutoResume(checked);
            notify.run();
        });
        scaleSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar bar, int progress, boolean fromUser) {
                int scale = AutomationManagerPreferences.AM_BAR_SCALE_MIN
                    + progress * AutomationManagerPreferences.AM_BAR_SCALE_STEP;
                ManagerLiveStatus.setText(scaleHeader[1], scale + "%");
                if (fromUser && !syncing[0]) {
                    AutomationManager.setAmBarScale(scale);
                    notify.run();
                }
            }
            public void onStartTrackingTouch(SeekBar bar) {}
            public void onStopTrackingTouch(SeekBar bar) {}
        });
        resetBtn.setOnClickListener(v -> {
            AutomationManager.resetAmBarDefaults();
            Control.resetAmBarPosition();
            lastOrderKey[0] = "";
            notify.run();
        });

        return () -> {
            syncing[0] = true;
            try {
                showBar.setChecked(AutomationManager.showActionButton());
                showBar.setTextColor(AutomationDesign.textPrimary());
                startExpanded.setChecked(AutomationManager.amBarExpanded());
                startExpanded.setTextColor(AutomationDesign.textPrimary());
                showShortcuts.setChecked(AutomationManager.amBarShowShortcuts());
                showShortcuts.setTextColor(AutomationDesign.textPrimary());
                showShortcuts.setEnabled(AutomationManager.amBarExpanded());
                showShortcuts.setAlpha(AutomationManager.amBarExpanded() ? 1f : 0.45f);
                cornerEyebrow.setTextColor(AutomationDesign.textEyebrow());
                int corner = AutomationManager.amBarCorner();
                int cornerSel = 0;
                for (int i = 0; i < cornerValues.length; i++) if (cornerValues[i] == corner) cornerSel = i;
                cornerSeg.setTag(cornerSel);
                for (int i = 0; i < cornerSeg.getChildCount(); i++) {
                    TextView tv = (TextView) cornerSeg.getChildAt(i);
                    boolean active = i == cornerSel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }
                autoResume.setChecked(AutomationManager.autoResume());
                autoResume.setTextColor(AutomationDesign.textPrimary());
                resumeHint.setTextColor(AutomationDesign.textMuted());

                int scale = AutomationManager.amBarScale();
                int progress = (scale - AutomationManagerPreferences.AM_BAR_SCALE_MIN)
                    / AutomationManagerPreferences.AM_BAR_SCALE_STEP;
                if (scaleSlider.getProgress() != progress) scaleSlider.setProgress(progress);
                scaleHeader[0].setTextColor(AutomationDesign.textPrimary());
                scaleHeader[1].setTextColor(AutomationDesign.teal());
                ManagerLiveStatus.setText(scaleHeader[1], scale + "%");
                AutomationDesign.styleSeekBar(scaleSlider);

                amoledEyebrow.setTextColor(AutomationDesign.textEyebrow());
                iconsEyebrow.setTextColor(AutomationDesign.textEyebrow());
                resetBtn.setTextColor(AutomationDesign.teal());
                resetBtn.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 8f)));

                int mode = AutomationManager.amBarAmoledMode();
                int sel = 0;
                for (int i = 0; i < amoledValues.length; i++) if (amoledValues[i] == mode) sel = i;
                amoledSeg.setTag(sel);
                for (int i = 0; i < amoledSeg.getChildCount(); i++) {
                    TextView tv = (TextView) amoledSeg.getChildAt(i);
                    boolean active = i == sel;
                    tv.setTextColor(active ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    tv.setTypeface(active ? Theme.medium() : android.graphics.Typeface.DEFAULT);
                    tv.setBackground(active ? AutomationDesign.card(ui, AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke(), 6f) : null);
                }

                StringBuilder key = new StringBuilder();
                for (AutomationManagerPreferences.BarIcon ic : AutomationManager.barIconOrder()) {
                    key.append(ic.id).append(AutomationManager.barIconEnabled(ic) ? '+' : '-').append(',');
                }
                if (!key.toString().equals(lastOrderKey[0])) {
                    lastOrderKey[0] = key.toString();
                    rebuildIcons.run();
                }
            } finally {
                syncing[0] = false;
            }
        };
    }

    private static Runnable buildScreenOverlaysSection(final Activity activity, final Context ui,
            final LinearLayout container, final Runnable[] refreshRef, final ManagerRules.Group sectionGroup) {
        final String[] ivModes = {"Off", "Lv · 15/14/12", "Lv · IV", "Lv · IV · 15/14/12", "Lv · IV · 15/14/12 · PvP"};
        final NearbyFeeds nearby = NearbyFeeds.get(ui);
        final boolean[] syncing = {false};
        final List<Runnable> painters = new ArrayList<>();
        final List<CheckBox> allChecks = new ArrayList<>();
        final List<TextView> allLabels = new ArrayList<>();

        Runnable notifyChanged = () -> {
            Control.refreshOverlays();
            if (refreshRef[0] != null) refreshRef[0].run();
        };

        // Helper for compact sub-section headers inside Screen overlays.
        java.util.function.Consumer<String> groupTitle = title -> {
            TextView tv = AutomationDesign.eyebrow(ui, title);
            LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
            lp.topMargin = Theme.dp(ui, allLabels.isEmpty() ? 2 : 10);
            lp.bottomMargin = Theme.dp(ui, 3);
            container.addView(tv, lp);
            allLabels.add(tv);
        };

        // Helper for a CheckBox directly backed by a real setting.
        java.util.function.BiConsumer<String, Object[]> addToggle = (label, hooks) -> {
            @SuppressWarnings("unchecked")
            java.util.function.BooleanSupplier getter = (java.util.function.BooleanSupplier) hooks[0];
            @SuppressWarnings("unchecked")
            java.util.function.Consumer<Boolean> setter = (java.util.function.Consumer<Boolean>) hooks[1];
            CheckBox cb = new CheckBox(ui);
            cb.setText(label);
            cb.setTextSize(12.5f);
            cb.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 3), 0, Theme.dp(ui, 3));
            container.addView(cb);
            cb.setOnCheckedChangeListener((btn, checked) -> {
                if (syncing[0]) return;
                if (checked != getter.getAsBoolean()) {
                    setter.accept(checked);
                    notifyChanged.run();
                }
            });
            allChecks.add(cb);
            painters.add(() -> {
                boolean on = getter.getAsBoolean();
                if (cb.isChecked() != on) cb.setChecked(on);
                cb.setTextColor(AutomationDesign.textPrimary());
            });
        };

        // 1. Floating buttons & controls
        groupTitle.accept("Floating buttons & controls");
        TextView settingsNote = new TextView(ui);
        settingsNote.setText("Main PGRazor Settings button always stays visible.");
        settingsNote.setTextSize(11f);
        settingsNote.setPadding(Theme.dp(ui, 4), 0, 0, Theme.dp(ui, 4));
        container.addView(settingsNote);
        painters.add(() -> settingsNote.setTextColor(AutomationDesign.textMuted()));

        addToggle.accept("Show joystick", new Object[]{
            (java.util.function.BooleanSupplier) Control::joystickVisible,
            (java.util.function.Consumer<Boolean>) Control::setJoystickVisible
        });
        final TextView[] joySizeVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Joystick size", joySizeVal, false, true, v -> {
            String[] labels = {"Auto (scales with UI)", "Small (48 dp)", "Medium (64 dp)", "Large (80 dp)", "Extra large (96 dp)"};
            int[] values = {Control.JOYSTICK_RADIUS_AUTO, 48, 64, 80, 96};
            AlertDialog dlg = new AlertDialog.Builder(ui).setTitle("Joystick size")
                .setItems(labels, (d, which) -> {
                    Control.setJoystickRadius(values[which]);
                    notifyChanged.run();
                }).setNegativeButton("Cancel", null).create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.show();
            Theme.chrome(dlg);
        });
        painters.add(() -> {
            int r = Control.joystickRadius();
            joySizeVal[0].setText(r == Control.JOYSTICK_RADIUS_AUTO ? "Auto" : r + " dp");
            joySizeVal[0].setTextColor(r == Control.JOYSTICK_RADIUS_AUTO ? AutomationDesign.textMuted() : AutomationDesign.teal());
        });

        addToggle.accept("AM floating button", new Object[]{
            (java.util.function.BooleanSupplier) AutomationManager::showActionButton,
            (java.util.function.Consumer<Boolean>) AutomationManager::setShowActionButton
        });
        addToggle.accept("Autopilot button", new Object[]{
            (java.util.function.BooleanSupplier) Control::vgpOverlay,
            (java.util.function.Consumer<Boolean>) Control::setVgpOverlay
        });
        addToggle.accept("Autopilot status pill", new Object[]{
            (java.util.function.BooleanSupplier) Control::vgpStatusOverlay,
            (java.util.function.Consumer<Boolean>) Control::setVgpStatusOverlay
        });
        addToggle.accept("Keep-all overlay button", new Object[]{
            (java.util.function.BooleanSupplier) Control::transferOverlayEnabled,
            (java.util.function.Consumer<Boolean>) Control::setTransferOverlayEnabled
        });
        addToggle.accept("Minimal AMOLED moon icon", new Object[]{
            (java.util.function.BooleanSupplier) Control::amoledIconVisible,
            (java.util.function.Consumer<Boolean>) Control::setAmoledIconVisible
        });
        addToggle.accept("Floating screenshot button", new Object[]{
            (java.util.function.BooleanSupplier) Control::screenshotButton,
            (java.util.function.Consumer<Boolean>) Control::setScreenshotButton
        });
        addToggle.accept("Screenshot native mode (no overlays/IVs)", new Object[]{
            (java.util.function.BooleanSupplier) Control::screenshotNative,
            (java.util.function.Consumer<Boolean>) Control::setScreenshotNative
        });

        // 2. Map & status overlays
        groupTitle.accept("Map & status overlays");
        addToggle.accept("Cooldown overlay", new Object[]{
            (java.util.function.BooleanSupplier) Control::cooldownOverlay,
            (java.util.function.Consumer<Boolean>) Control::setCooldownOverlay
        });
        addToggle.accept("Local time overlay", new Object[]{
            (java.util.function.BooleanSupplier) Control::localTimeOverlay,
            (java.util.function.Consumer<Boolean>) Control::setLocalTimeOverlay
        });
        addToggle.accept("Count encounters (24h)", new Object[]{
            (java.util.function.BooleanSupplier) Control::encounterCounter,
            (java.util.function.Consumer<Boolean>) Control::setEncounterCounter
        });
        addToggle.accept("Encounter count on map", new Object[]{
            (java.util.function.BooleanSupplier) Control::encounterOverlay,
            (java.util.function.Consumer<Boolean>) Control::setEncounterOverlay
        });
        addToggle.accept("Nearby overlay", new Object[]{
            (java.util.function.BooleanSupplier) () -> nearby.overlay() != NearbyFeeds.OVERLAY_OFF,
            (java.util.function.Consumer<Boolean>) nearby::setOverlay
        });
        final TextView[] nearbyAlphaVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Nearby background opacity", nearbyAlphaVal, false, true, v -> {
            int[] values = {20, 40, 60, 80, 100};
            String[] labels = {"20%", "40%", "60%", "80%", "100%"};
            AlertDialog dlg = new AlertDialog.Builder(ui).setTitle("Nearby opacity")
                .setItems(labels, (d, which) -> {
                    nearby.setOverlayAlpha(values[which]);
                    notifyChanged.run();
                }).setNegativeButton("Cancel", null).create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.show();
            Theme.chrome(dlg);
        });
        final TextView[] nearbyTapVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Nearby tap action", nearbyTapVal, false, true, v -> {
            int next = nearby.overlayTap() == NearbyFeeds.TAP_TELEPORT ? NearbyFeeds.TAP_WALK : NearbyFeeds.TAP_TELEPORT;
            nearby.setOverlayTap(next);
            notifyChanged.run();
        });
        painters.add(() -> {
            nearbyAlphaVal[0].setText(nearby.overlayAlpha() + "%");
            nearbyAlphaVal[0].setTextColor(AutomationDesign.teal());
            nearbyTapVal[0].setText(nearby.overlayTap() == NearbyFeeds.TAP_TELEPORT ? "Teleport" : "Walk");
            nearbyTapVal[0].setTextColor(AutomationDesign.teal());
        });
        addToggle.accept("Show rewards pill", new Object[]{
            (java.util.function.BooleanSupplier) Control::showRewards,
            (java.util.function.Consumer<Boolean>) Control::setShowRewards
        });
        addToggle.accept("Buddy EP overlay", new Object[]{
            (java.util.function.BooleanSupplier) BuddyEmotionSettings::overlaySetting,
            (java.util.function.Consumer<Boolean>) BuddyEmotionSettings::setOverlay
        });
        addToggle.accept("Gym Slotter & Feeder overlay", new Object[]{
            (java.util.function.BooleanSupplier) GymAutomationSettings::overlayEnabled,
            (java.util.function.Consumer<Boolean>) GymAutomationSettings::setOverlay
        });

        // 3. Catch, egg & storage labels
        groupTitle.accept("Catch, egg & storage labels");
        addToggle.accept("Catch preview", new Object[]{
            (java.util.function.BooleanSupplier) Control::catchPreview,
            (java.util.function.Consumer<Boolean>) Control::setCatchPreview
        });
        addToggle.accept("Show catch chance", new Object[]{
            (java.util.function.BooleanSupplier) Control::catchChanceShown,
            (java.util.function.Consumer<Boolean>) Control::setCatchChanceShown
        });
        addToggle.accept("Catch berries & overlay", new Object[]{
            (java.util.function.BooleanSupplier) Control::encounterBerryEnabled,
            (java.util.function.Consumer<Boolean>) Control::setEncounterBerryEnabled
        });
        final TextView[] ivCatchVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Encounter IV label", ivCatchVal, false, true, v -> {
            Control.setIvCatchMode(Control.nextIvMode(Control.ivCatchMode()));
            notifyChanged.run();
        });
        final TextView[] ivOwnedVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Pokémon stats IV label", ivOwnedVal, false, true, v -> {
            Control.setIvOwnedMode(Control.nextIvMode(Control.ivOwnedMode()));
            notifyChanged.run();
        });
        final TextView[] storageIvVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Storage list IV label", storageIvVal, false, true, v -> {
            Control.setStorageIvMode(Control.nextIvMode(Control.storageIvMode()));
            notifyChanged.run();
        });
        painters.add(() -> {
            int c = Control.ivCatchMode(), o = Control.ivOwnedMode(), s = Control.storageIvMode();
            ivCatchVal[0].setText(c >= 0 && c < ivModes.length ? ivModes[c] : "Off");
            ivCatchVal[0].setTextColor(c == 0 ? AutomationDesign.textMuted() : AutomationDesign.teal());
            ivOwnedVal[0].setText(o >= 0 && o < ivModes.length ? ivModes[o] : "Off");
            ivOwnedVal[0].setTextColor(o == 0 ? AutomationDesign.textMuted() : AutomationDesign.teal());
            storageIvVal[0].setText(s >= 0 && s < ivModes.length ? ivModes[s] : "Off");
            storageIvVal[0].setTextColor(s == 0 ? AutomationDesign.textMuted() : AutomationDesign.teal());
        });
        addToggle.accept("Egg Preview", new Object[]{
            (java.util.function.BooleanSupplier) Control::eggPreview,
            (java.util.function.Consumer<Boolean>) Control::setEggPreview
        });

        // 4. Appearance & privacy
        groupTitle.accept("Appearance & privacy");
        CheckBox darkCb = new CheckBox(ui);
        darkCb.setText("Dark theme");
        darkCb.setTextSize(12.5f);
        darkCb.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 3), 0, Theme.dp(ui, 3));
        container.addView(darkCb);
        darkCb.setOnCheckedChangeListener((btn, checked) -> {
            if (syncing[0] || checked == Control.darkTheme()) return;
            Control.setDarkTheme(checked);
            Control.applyOverlayTheme();
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        allChecks.add(darkCb);
        painters.add(() -> {
            boolean on = Control.darkTheme();
            if (darkCb.isChecked() != on) darkCb.setChecked(on);
            darkCb.setTextColor(AutomationDesign.textPrimary());
        });

        final TextView[] scaleVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Overlay scale", scaleVal, false, true, v -> {
            final int[] values = {100, 75, 50, 25};
            String[] labels = {"100%", "75%", "50%", "25%"};
            int selected = 0;
            for (int i = 0; i < values.length; i++) if (values[i] == Control.uiScalePercent()) selected = i;
            AlertDialog dlg = new AlertDialog.Builder(ui).setTitle("Overlay scale")
                .setSingleChoiceItems(labels, selected, (d, which) -> {
                    Control.setUiScalePercent(values[which]);
                    notifyChanged.run();
                    d.dismiss();
                }).setNegativeButton("Cancel", null).create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.show();
            Theme.chrome(dlg);
        });
        painters.add(() -> {
            scaleVal[0].setText(Control.uiScalePercent() + "%");
            scaleVal[0].setTextColor(AutomationDesign.teal());
        });

        addToggle.accept("Conceal username", new Object[]{
            (java.util.function.BooleanSupplier) Control::concealUsername,
            (java.util.function.Consumer<Boolean>) Control::setConcealUsername
        });
        final TextView[] concealNameVal = new TextView[1];
        final LinearLayout concealNameRow = AutomationDesign.subRow(ui, container, "Replacement name", concealNameVal, false, true, v -> {
            EditText edit = new EditText(ui);
            edit.setSingleLine(true);
            edit.setText(Control.concealUsernameText());
            AlertDialog dlg = new AlertDialog.Builder(ui).setTitle("Replacement name").setView(edit)
                .setNeutralButton("Default", (d, w) -> {
                    Control.setConcealUsernameText(Control.CONCEAL_USERNAME_DEFAULT);
                    notifyChanged.run();
                })
                .setNegativeButton("Cancel", null)
                .setPositiveButton("Save", null).create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.setOnShowListener(x -> {
                Theme.style(edit);
                Theme.chrome(dlg);
                dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(w -> {
                    String entered = edit.getText().toString().trim();
                    if (!Control.validConcealUsernameText(entered)) {
                        edit.setError("Enter 1–" + Control.CONCEAL_USERNAME_MAX_LEN + " letters or numbers.");
                        return;
                    }
                    Control.setConcealUsernameText(entered);
                    notifyChanged.run();
                    dlg.dismiss();
                });
            });
            dlg.show();
        });
        painters.add(() -> {
            boolean on = Control.concealUsername();
            concealNameVal[0].setText(Control.concealUsernameText());
            concealNameVal[0].setTextColor(on ? AutomationDesign.teal() : AutomationDesign.textMuted());
            concealNameRow.setAlpha(on ? 1f : 0.45f);
            concealNameRow.setEnabled(on);
        });

        // 5. Quick actions
        groupTitle.accept("Quick actions");
        final TextView[] posVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Overlay positions", posVal, false, true,
            v -> Control.openOverlayPositions());
        final TextView[] amoledVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Open Minimal AMOLED", amoledVal, false, true, v -> {
            AodArchive.chooseManually();
            Control.setPowerMode(1);
            Control.refreshOverlays();
        });
        final TextView[] hideVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Hide all overlays", hideVal, false, true,
            v -> Control.confirmHideOverlays());
        painters.add(() -> {
            posVal[0].setText("Move / reset");
            posVal[0].setTextColor(AutomationDesign.teal());
            amoledVal[0].setText("Open");
            amoledVal[0].setTextColor(AutomationDesign.teal());
            hideVal[0].setText("3-finger restores");
            hideVal[0].setTextColor(AutomationDesign.textMuted());
        });

        return () -> {
            syncing[0] = true;
            for (TextView tv : allLabels) tv.setTextColor(AutomationDesign.textEyebrow());
            for (Runnable p : painters) p.run();
            int enabledCount = 0;
            for (CheckBox cb : allChecks) if (cb.isChecked()) enabledCount++;
            sectionGroup.update(enabledCount + "/" + allChecks.size() + " on", enabledCount > 0);
            syncing[0] = false;
        };
    }

    /**
     * Builds the Auto-tag catches card inside Global Settings. Every rule (including Location /
     * country) is checked by default; the master switch starts off until enabled by the user.
     */
    private static Runnable buildAutoTagSection(final Activity activity, final Context ui,
            final LinearLayout container, final Runnable[] refreshRef) {
        final boolean[] syncing = {false};

        final android.widget.Switch enableSwitch = new android.widget.Switch(ui);
        enableSwitch.setText("Auto-tag kept catches");
        enableSwitch.setTextSize(13f);
        enableSwitch.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 6));
        container.addView(enableSwitch);

        AutoTagPreferences tags = AutomationManager.autoTag;
        CheckBox create = new CheckBox(ui);
        create.setText("Create tag if it doesn’t exist");
        create.setOnCheckedChangeListener((v,checked)->{
            if(syncing[0])return;
            tags.create=checked;
            Control.saveSettings();
        });
        container.addView(create);
        android.widget.Button edit = new android.widget.Button(ui);
        edit.setText("Edit tag names");
        edit.setAllCaps(false);
        container.addView(edit);
        edit.setOnClickListener(v->{
            String[] labels=AutoTagPreferences.TAGS.clone();
            for(int i=0;i<labels.length;i++) {
                String name=tags.label(labels[i]);
                if(!name.equals(labels[i])) labels[i]+=" → "+name;
            }
            new android.app.AlertDialog.Builder(ui).setTitle("Tag names").setItems(labels,(dialog,index)->{
                String key=AutoTagPreferences.TAGS[index];
                android.widget.EditText input=new android.widget.EditText(ui);
                input.setSingleLine(true);
                input.setText(tags.label(key));
                android.app.AlertDialog editor=new android.app.AlertDialog.Builder(ui).setTitle(key)
                    .setMessage("Used for future matches. Clear to restore the default. Level and league names keep their thresholds.")
                    .setView(input).setNegativeButton("Cancel",null).setPositiveButton("Save",null).show();
                editor.getButton(-1).setOnClickListener(save->{
                    String name=input.getText().toString().trim();
                    if(!AutoTagPreferences.validName(name)){input.setError("Use up to 24 characters without |");return;}
                    tags.rename(key,name);
                    Control.saveSettings();
                    editor.dismiss();
                });
            }).show();
        });
        android.widget.Button scan=new android.widget.Button(ui);
        scan.setAllCaps(false);
        scan.setText("Tag existing Pokémon");
        container.addView(scan);
        scan.setOnClickListener(v->{
            if(tags.scan!=0){
                tags.scan=0;
                tags.setStatus("Storage scan cancelled");
                scan.setText("Tag existing Pokémon");
                return;
            }
            new android.app.AlertDialog.Builder(ui).setTitle("Tag existing Pokémon?")
                .setMessage("Apply selected rules to storage once, adding missing tags and removing stale tags for enabled rules. Custom tags and country rules are kept.")
                .setNegativeButton("Cancel",null).setPositiveButton("Start",(dialog,which)->{
                    tags.scan=android.os.SystemClock.elapsedRealtime();
                    tags.setStatus("Starting storage scan…");
                    scan.setText("Stop storage scan");
                }).show();
        });
        final CheckBox locationCheck = new CheckBox(ui);
        locationCheck.setText("Tag by location (country)");
        locationCheck.setTextSize(12.5f);
        locationCheck.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 2), 0, Theme.dp(ui, 4));
        container.addView(locationCheck);

        final TextView[] rulesVal = new TextView[1];
        AutomationDesign.subRow(ui, container, "Tag rules", rulesVal, false, true, v -> {
            final int current = AutomationManager.autoTagMask();
            final boolean[] checked = new boolean[AutoTagPreferences.RULE_FLAGS.length];
            for (int i = 0; i < checked.length; i++) {
                checked[i] = (current & AutoTagPreferences.RULE_FLAGS[i]) != 0;
            }
            AlertDialog dlg = new AlertDialog.Builder(ui)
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
            DialogLifecycle.bind(activity, dlg, () -> {});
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

        final TextView statusTv = new TextView(ui);
        statusTv.setTextSize(11.5f);
        statusTv.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 8), Theme.dp(ui, 2), Theme.dp(ui, 2));
        container.addView(statusTv);

        enableSwitch.setOnCheckedChangeListener((btn, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAutoTagEnabled(checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });
        locationCheck.setOnCheckedChangeListener((btn, checked) -> {
            if (syncing[0]) return;
            AutomationManager.setAutoTagRuleEnabled(AutoTagPreferences.RULE_LOCATION, checked);
            if (refreshRef[0] != null) refreshRef[0].run();
        });

        return () -> {
            syncing[0] = true;
            boolean on = AutomationManager.autoTagEnabled();
            create.setChecked(tags.create);
            scan.setText(tags.scan==0?"Tag existing Pokémon":"Stop storage scan");
            boolean locOn = AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_LOCATION);
            if (enableSwitch.isChecked() != on) enableSwitch.setChecked(on);
            if (locationCheck.isChecked() != locOn) locationCheck.setChecked(locOn);
            int count = AutomationManager.autoTagRuleCount();
            rulesVal[0].setText(count + " / " + AutoTagPreferences.RULE_FLAGS.length + " on");
            rulesVal[0].setTextColor(count > 0 ? AutomationDesign.teal() : AutomationDesign.textMuted());
            gymCpVal[0].setText("≥ " + AutomationManager.autoTagGymMinCp() + " CP");
            gymCpVal[0].setTextColor(AutomationManager.autoTagRuleEnabled(AutoTagPreferences.RULE_GYM)
                ? AutomationDesign.teal() : AutomationDesign.textMuted());
            String loc = Control.autoTagCurrentCountry();
            String last = AutomationManager.autoTagStatus();
            StringBuilder note = new StringBuilder();
            note.append(tags.create?"Dynamically adds/removes managed tags on kept Pokémon every 15 min while AM runs.":"Dynamically updates existing managed tags on kept Pokémon every 15 min while AM runs.");
            if (locOn) {
                note.append(" Location: ").append(loc.isEmpty() ? "resolving…" : loc).append('.');
            }
            if (!last.isEmpty()) note.append('\n').append(last);
            statusTv.setText(note.toString());
            statusTv.setTextColor(on ? AutomationDesign.teal() : AutomationDesign.textMuted());
            syncing[0] = false;
        };
    }

    private interface IntConsumerCompat { void accept(int value); }

    private static void promptBoostInterval(Activity activity, Context ui, String title,
            int currentMin, final IntConsumerCompat onSave) {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(Theme.dp(ui, 16), Theme.dp(ui, 8), Theme.dp(ui, 16), Theme.dp(ui, 4));

        final boolean useHoursInit = currentMin >= 60 && currentMin % 60 == 0;
        final int[] unitHours = {useHoursInit ? 1 : 0};
        final EditText input = new EditText(ui);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(useHoursInit ? currentMin / 60 : currentMin));
        input.setSelection(input.getText().length());

        final TextView hint = new TextView(ui);
        hint.setTextSize(11.5f);
        hint.setTextColor(AutomationDesign.textMuted());
        hint.setText(useHoursInit
            ? "Enter 0–24 hours (0 = use as soon as the boost ends)."
            : "Enter 0–1440 minutes (0 = use as soon as the boost ends).");
        hint.setPadding(0, 0, 0, Theme.dp(ui, 8));
        box.addView(hint);

        box.addView(AutomationDesign.segmentedControl(ui, new String[]{"Minutes", "Hours"}, unitHours[0], sel -> {
            unitHours[0] = sel;
            hint.setText(sel == 1
                ? "Enter 0–24 hours (0 = use as soon as the boost ends)."
                : "Enter 0–1440 minutes (0 = use as soon as the boost ends).");
        }));

        LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(-1, -2);
        ilp.topMargin = Theme.dp(ui, 10);
        box.addView(input, ilp);

        AlertDialog dlg = new AlertDialog.Builder(ui)
            .setTitle(title)
            .setView(box)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        DialogLifecycle.bind(activity, dlg, () -> {});
        dlg.show();
        Theme.chrome(dlg);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            int n;
            try {
                n = Integer.parseInt(input.getText().toString().trim());
            } catch (NumberFormatException e) {
                input.setError("Enter a number");
                return;
            }
            int minutes = unitHours[0] == 1 ? n * 60 : n;
            if (n < 0 || minutes > AutomationManagerPreferences.BOOST_MAX_INTERVAL_MIN) {
                input.setError(unitHours[0] == 1 ? "Enter 0–24" : "Enter 0–1440");
                return;
            }
            onSave.accept(minutes);
            dlg.dismiss();
        });
    }

    private static void promptBoundedNumber(Activity activity, Context ui, String title, String message,
            int current, final int min, final int max, final IntConsumerCompat onSave) {
        final EditText input = new EditText(ui);
        input.setSingleLine(true);
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(String.valueOf(current));
        input.setSelection(input.getText().length());
        AlertDialog dlg = new AlertDialog.Builder(ui)
            .setTitle(title)
            .setMessage(message)
            .setView(input)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        DialogLifecycle.bind(activity, dlg, () -> {});
        dlg.show();
        Theme.chrome(dlg);
        dlg.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            String raw = input.getText().toString().trim();
            int n;
            try {
                n = Integer.parseInt(raw);
            } catch (NumberFormatException e) {
                input.setError("Enter a number");
                return;
            }
            if (n < min || n > max) {
                input.setError("Enter " + min + "–" + max);
                return;
            }
            onSave.accept(n);
            dlg.dismiss();
        });
    }

    static boolean phoneLayout(Context ui) {
        return ui.getResources().getConfiguration().screenWidthDp < 412;
    }

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Context ui = Theme.wrap(activity);
        final Dialog managerDialog = new Dialog(ui);
        managerDialog.requestWindowFeature(Window.FEATURE_NO_TITLE);

        android.content.res.Configuration config = ui.getResources().getConfiguration();
        final boolean phone = phoneLayout(ui);
        final boolean stackControls = phone && (config.screenWidthDp < 360 || config.fontScale > 1.1f);
        final int target = Theme.dp(ui, 48);

        // Keep only Done fixed so the controls and plan share the phone's scroll viewport.
        final LinearLayout root = new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);

        final ScrollView scroll = new ScrollView(ui);
        scroll.setFillViewport(true);
        scroll.setVerticalScrollBarEnabled(false);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));
        final LinearLayout page = new LinearLayout(ui);
        page.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(page);

        // =========================================================================
        // A. HEADER
        // =========================================================================
        final LinearLayout topHeader = new LinearLayout(ui);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        int pageGutter = SettingsUi.gutter(ui);
        topHeader.setPadding(Theme.dp(ui, pageGutter), Theme.dp(ui, 8),
            Theme.dp(ui, pageGutter), Theme.dp(ui, phone ? 8 : 10));
        page.addView(topHeader, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(ui);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(-1, -2);
        trp.bottomMargin = Theme.dp(ui, 9);
        topHeader.addView(titleRow, trp);

        TextView titleTv = SettingsUi.title(ui, "Automation Manager");
        titleTv.setMinHeight(target);
        titleTv.setGravity(Gravity.CENTER_VERTICAL);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView helpBtn = headerChip(ui, "?", "Help");
        titleRow.addView(helpBtn, new LinearLayout.LayoutParams(target, target));

        final TextView amMapBtn = headerChip(ui, "AM", "Show or hide action button on map");
        titleRow.addView(amMapBtn, new LinearLayout.LayoutParams(target, target));

        LinearLayout searchBar = new LinearLayout(ui);
        searchBar.setOrientation(LinearLayout.HORIZONTAL);
        searchBar.setGravity(Gravity.CENTER_VERTICAL);
        searchBar.setPadding(Theme.dp(ui, 12), 0, 0, 0);
        SettingsUi.SearchGlyph glass = new SettingsUi.SearchGlyph(ui);
        searchBar.addView(glass, new LinearLayout.LayoutParams(Theme.dp(ui, 18), Theme.dp(ui, 18)));
        final EditText searchInput = new EditText(ui);
        searchInput.setSingleLine(true);
        searchInput.setHint("Search global settings…");
        searchInput.setImeOptions(android.view.inputmethod.EditorInfo.IME_ACTION_SEARCH);
        searchInput.setTextSize(Theme.TYPE_BODY);
        searchInput.setMinHeight(target);
        searchBar.addView(searchInput, new LinearLayout.LayoutParams(0, -2, 1f));
        SettingsUi.ClearGlyph clearSearch = new SettingsUi.ClearGlyph(ui);
        clearSearch.setContentDescription("Clear search");
        clearSearch.setVisibility(View.GONE);
        clearSearch.setOnClickListener(v -> searchInput.setText(""));
        searchBar.addView(clearSearch, new LinearLayout.LayoutParams(target, target));
        LinearLayout.LayoutParams searchPadding = new LinearLayout.LayoutParams(-1, -2);
        searchPadding.bottomMargin = Theme.dp(ui, 12);
        topHeader.addView(searchBar, searchPadding);

        // Preset selector + Save / Overflow (⋮)
        final ManagerPresets presets = new ManagerPresets(ui);
        LinearLayout presetRow = new LinearLayout(ui);
        presetRow.setOrientation(LinearLayout.HORIZONTAL);
        presetRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams prp = new LinearLayout.LayoutParams(-1, -2);
        prp.bottomMargin = Theme.dp(ui, 8);
        topHeader.addView(presetRow, prp);

        final Button picker = new Button(ui);
        picker.setAllCaps(false);
        picker.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
        picker.setMaxLines(2);
        picker.setTextSize(13f);
        picker.setTypeface(Theme.medium());
        picker.setPadding(Theme.dp(ui, 12), 0, Theme.dp(ui, 12), 0);
        picker.setStateListAnimator(null);
        picker.setElevation(0);
        picker.setMinHeight(target);
        LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(0, -2, 1f);
        pickerLp.rightMargin = Theme.dp(ui, 7);
        presetRow.addView(picker, pickerLp);

        final Button saveBtn = new Button(ui);
        saveBtn.setAllCaps(false);
        saveBtn.setText("Save");
        if (phone) {
            saveBtn.setMinWidth(target);
            saveBtn.setMinimumWidth(target);
        }
        saveBtn.setSingleLine(true);
        saveBtn.setTextSize(12.5f);
        saveBtn.setTypeface(Theme.medium());
        saveBtn.setPadding(Theme.dp(ui, 12), 0, Theme.dp(ui, 12), 0);
        saveBtn.setStateListAnimator(null);
        saveBtn.setElevation(0);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(-2, target);
        saveLp.rightMargin = Theme.dp(ui, 7);
        presetRow.addView(saveBtn, saveLp);

        final Button overflowBtn = new Button(ui);
        overflowBtn.setAllCaps(false);
        overflowBtn.setText("⋮");
        overflowBtn.setContentDescription("Preset options");
        overflowBtn.setTextSize(16f);
        overflowBtn.setTypeface(Theme.medium());
        overflowBtn.setPadding(Theme.dp(ui, 10), 0, Theme.dp(ui, 10), 0);
        overflowBtn.setStateListAnimator(null);
        overflowBtn.setElevation(0);
        presetRow.addView(overflowBtn, new LinearLayout.LayoutParams(target, target));

        // Compact Live Status & Activity Log strip
        final LinearLayout statusCard = new LinearLayout(ui);
        statusCard.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams sclp = new LinearLayout.LayoutParams(-1, -2);
        sclp.bottomMargin = Theme.dp(ui, 8);
        topHeader.addView(statusCard, sclp);

        LinearLayout statusHead = new LinearLayout(ui);
        statusHead.setOrientation(LinearLayout.HORIZONTAL);
        statusHead.setGravity(Gravity.CENTER_VERTICAL);
        statusHead.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 6), Theme.dp(ui, 10), Theme.dp(ui, 5));
        statusCard.addView(statusHead);

        final SettingsUi.Dot statusDot = new SettingsUi.Dot(ui, AutomationDesign.textMuted());
        LinearLayout.LayoutParams dotLp = new LinearLayout.LayoutParams(Theme.dp(ui, 7), Theme.dp(ui, 7));
        dotLp.rightMargin = Theme.dp(ui, 7);
        statusHead.addView(statusDot, dotLp);

        final TextView statusBadge = new TextView(ui);
        statusBadge.setText("Ready");
        statusBadge.setTextSize(11.5f);
        statusBadge.setTypeface(Theme.medium());
        statusBadge.setIncludeFontPadding(false);
        statusHead.addView(statusBadge, new LinearLayout.LayoutParams(0, -2, 1f));


        final View statusDivider = new View(ui);
        statusCard.addView(statusDivider, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1))));

        final TextView statusLog = new TextView(ui);
        statusLog.setTypeface(Theme.mono());
        statusLog.setTextSize(10.8f);
        statusLog.setLineSpacing(Theme.dp(ui, 1.5f), 1.12f);
        statusLog.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 6), Theme.dp(ui, 10), Theme.dp(ui, 7));
        ScrollView console = new ScrollView(ui);
        console.addView(statusLog);
        if (phone) {
            // Let Android pass unconsumed drags at either log boundary to the page.
            console.setNestedScrollingEnabled(true);
        } else {
            console.setOnTouchListener((v, event) -> {
                if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                        && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                    v.getParent().requestDisallowInterceptTouchEvent(true);
                }
                return false;
            });
        }
        statusCard.addView(console, -1, Theme.dp(ui, phone ? 42 : 54));

        // Primary Start / Stop CTA
        final Button enabled = new Button(ui);
        enabled.setAllCaps(false);
        enabled.setSingleLine(false);
        enabled.setMaxLines(2);
        enabled.setEllipsize(TextUtils.TruncateAt.END);
        enabled.setTextSize(14f);
        enabled.setTypeface(Theme.medium());
        enabled.setGravity(Gravity.CENTER);
        enabled.setStateListAnimator(null);
        enabled.setElevation(0);
        enabled.setMinHeight(Theme.dp(ui, 44));
        enabled.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 8), Theme.dp(ui, 14), Theme.dp(ui, 8));
        final LinearLayout planControls = new LinearLayout(ui);
        LinearLayout secondary = planControls;
        if (stackControls) {
            planControls.setOrientation(LinearLayout.VERTICAL);
            secondary = new LinearLayout(ui);
            planControls.addView(secondary, -1, -2);
        }
        final Button pausePlan = new Button(ui);
        final Button skipPlan = new Button(ui);
        skipPlan.setText("Skip");
        for (Button control : new Button[]{pausePlan, skipPlan}) {
            control.setAllCaps(false);
            control.setMinWidth(0);
            control.setMinimumWidth(0);
            control.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, false)));
            control.setTextColor(Color.WHITE);
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, -2, 1);
            cell.rightMargin = Theme.dp(ui, 4);
            if (phone) {
                control.setMinHeight(target);
                control.setTextSize(14f);
                control.setTypeface(Theme.medium());
                control.setPadding(Theme.dp(ui, 4), 0, Theme.dp(ui, 4), 0);
            }
            if (stackControls) {
                cell.bottomMargin = Theme.dp(ui, 6);
                if (control == skipPlan) cell.rightMargin = 0;
            }
            secondary.addView(control, cell);
        }
        enabled.setMinimumWidth(0);
        enabled.setMinWidth(0);
        if (phone) {
            enabled.setMinHeight(target);
            enabled.setPadding(Theme.dp(ui, 4), 0, Theme.dp(ui, 4), 0);
        }
        planControls.addView(enabled, stackControls
            ? new LinearLayout.LayoutParams(-1, -2)
            : new LinearLayout.LayoutParams(0, -2, 1.25f));
        topHeader.addView(planControls, new LinearLayout.LayoutParams(-1, -2));


        // =========================================================================
        // B & C. GLOBAL SETTINGS + ACTIVITIES
        // =========================================================================
        final LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(ui, pageGutter), Theme.dp(ui, 10),
            Theme.dp(ui, pageGutter), 0);
        page.addView(body, new LinearLayout.LayoutParams(-1, -2));

        final ManagerActivities[] editorRef = new ManagerActivities[1];
        final Runnable[] refreshRef = new Runnable[1];
        final ManagerRules rules = new ManagerRules(body,
            () -> {
                if (editorRef[0] != null) editorRef[0].openAddPicker();
            },
            () -> {
                if (AutomationManager.active()) {
                    android.widget.Toast.makeText(ui, "Stop the active session to change plan cycles.", android.widget.Toast.LENGTH_SHORT).show();
                    return;
                }
                promptBoundedNumber(activity, ui, "Repeat full plan",
                    "Enter how many times to run the full plan. 0 means repeat until stopped.",
                    AutomationManager.planCycles(), 0, 999, n -> {
                        AutomationManager.setPlanCycles(n);
                        if (refreshRef[0] != null) refreshRef[0].run();
                    });
            });
        final ManagerActivities editor = new ManagerActivities(activity, rules.activities.content, phone);
        editorRef[0] = editor;

        rules.multiAccount.addSearchKeywords("multi account profile switch order cooldown return first play time watchdog");
        rules.multiAccount.buildContentOnOpen(() -> buildMultiAccountSection(activity, ui, rules.multiAccount.content, refreshRef, rules.multiAccount));

        rules.spinManager.addSearchKeywords("pokestop spin limit cap rolling 24 hours 7 days weekly remaining manual usage enable disable toggle pause");
        final TextView[] spinCap = {null};
        AutomationDesign.subRow(ui, rules.spinManager.content, "Rolling 24-hour limit", spinCap, true, false,
            v -> promptBoundedNumber(activity, ui, "Rolling 24-hour limit",
                "Set the per-account rolling 24-hour PokéStop spin cap (" + SpinManager.MIN_LIMIT
                    + "–" + String.format(java.util.Locale.US, "%,d", SpinManager.MAX_DAILY_LIMIT) + "). Default is 1,200.",
                SpinManager.dailyLimit(), SpinManager.MIN_LIMIT, SpinManager.MAX_DAILY_LIMIT, limit -> {
                    if (SpinManager.setDailyLimit(limit)) refreshRef[0].run();
                    else android.widget.Toast.makeText(ui, "Could not save 24-hour limit", android.widget.Toast.LENGTH_SHORT).show();
                }));
        final TextView[] manualSpins = {null};
        AutomationDesign.subRow(ui, rules.spinManager.content, "Spins already used (24h)", manualSpins, true, false,
            v -> {
                int cap = SpinManager.dailyLimit();
                promptBoundedNumber(activity, ui, "Spins already used (24h)",
                    "Enter your actual rolling 24-hour total (0–" + String.format(java.util.Locale.US, "%,d", cap)
                        + "). This replaces the current count instead of adding to it. Future spins count on top, and this entry expires 24 hours after you save it.",
                    Math.min(SpinManager.manualCount(), cap), 0, cap, count -> {
                        if (SpinManager.setManual(count)) refreshRef[0].run();
                        else android.widget.Toast.makeText(ui, "Could not save 24h spin usage", android.widget.Toast.LENGTH_SHORT).show();
                    });
            });
        final TextView[] spinWeeklyCap = {null};
        AutomationDesign.subRow(ui, rules.spinManager.content, "Rolling 7-day limit", spinWeeklyCap, true, false,
            v -> promptBoundedNumber(activity, ui, "Rolling 7-day limit",
                "Set the per-account rolling 7-day (168h) PokéStop spin cap (" + SpinManager.MIN_LIMIT
                    + "–" + String.format(java.util.Locale.US, "%,d", SpinManager.MAX_WEEKLY_LIMIT) + "). Default is 7,000.",
                SpinManager.weeklyLimit(), SpinManager.MIN_LIMIT, SpinManager.MAX_WEEKLY_LIMIT, limit -> {
                    if (SpinManager.setWeeklyLimit(limit)) refreshRef[0].run();
                    else android.widget.Toast.makeText(ui, "Could not save 7-day limit", android.widget.Toast.LENGTH_SHORT).show();
                }));
        final TextView[] manualWeeklySpins = {null};
        AutomationDesign.subRow(ui, rules.spinManager.content, "Spins already used (7d)", manualWeeklySpins, true, false,
            v -> {
                int cap = SpinManager.weeklyLimit();
                promptBoundedNumber(activity, ui, "Spins already used (7d)",
                    "Enter your actual rolling 7-day total (0–" + String.format(java.util.Locale.US, "%,d", cap)
                        + "). This replaces the current 7-day count instead of adding to it. Future spins count on top, and this entry expires 7 days after you save it.",
                    Math.min(SpinManager.weeklyManualCount(), cap), 0, cap, count -> {
                        if (SpinManager.setWeeklyManual(count)) refreshRef[0].run();
                        else android.widget.Toast.makeText(ui, "Could not save 7d spin usage", android.widget.Toast.LENGTH_SHORT).show();
                    });
            });
        final TextView spinUsage = SettingsUi.text(ui, "", 12, AutomationDesign.textMuted());
        spinUsage.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), Theme.dp(ui, 2), 0);
        rules.spinManager.content.addView(spinUsage);

        // --- 1. Catch & spin (Tier-2 Card) ---
        LinearLayout lanes = rules.area.content;
        rules.area.addSearchKeywords("catch spin batch smart autopilot go plus area radius speed randomize bag full reserve poke great ultra prioritize lucky egg star piece boost auto claim research gate");

        final String[] catchModes = {"Batch Catch", "Smart Catch"};
        final TextView[] catchModeVal = new TextView[1];
        AutomationDesign.subRow(ui, lanes, "Catch mode", catchModeVal, true, false,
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
        batchHelp.setTextSize(11.5f);
        batchHelp.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), Theme.dp(ui, 2), Theme.dp(ui, 2));
        lanes.addView(batchHelp);

        final TextView[] catchHeader = sliderHeader(ui, lanes, "Auto Area Catch",
            "0–" + AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M + " m", 10);
        final SeekBar radiusSlider = new SeekBar(ui);
        radiusSlider.setContentDescription("Auto Area Catch radius in metres");
        radiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_CATCH_MAX_M);
        lanes.addView(radiusSlider);

        final CheckBox catchWhileWalking = new CheckBox(ui);
        catchWhileWalking.setText("Catch while walking between activities");
        catchWhileWalking.setTextSize(12.5f);
        catchWhileWalking.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 2));
        lanes.addView(catchWhileWalking);

        // Only the running Scanner step owns the catch lane.
        final LinearLayout shinyConflictBanner = AutomationDesign.amberBanner(ui,
            "Shiny Scanner activity is running — Auto Area Catch is suspended. Tap to open Shiny Scanner.");
        shinyConflictBanner.setClickable(true);
        shinyConflictBanner.setFocusable(true);
        shinyConflictBanner.setOnClickListener(v -> ShinyScanner.show(activity));
        LinearLayout.LayoutParams scblp = new LinearLayout.LayoutParams(-1, -2);
        scblp.topMargin = Theme.dp(ui, 4);
        scblp.bottomMargin = Theme.dp(ui, 4);
        lanes.addView(shinyConflictBanner, scblp);

        final TextView[] catchSpeedVal = new TextView[1];
        final LinearLayout catchSpeedRow = AutomationDesign.subRow(ui, lanes, "Catch speed", catchSpeedVal, true, false, v -> {
            int current = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
            String[] speeds = Arrays.copyOf(SmartCatchSettings.SPEED_NAMES, SmartCatchSettings.speedIndex(5));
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
        final LinearLayout smartOptionsRow = AutomationDesign.subRow(ui, lanes, "Smart Catch options", smartOptVal, false, true,
            v -> SmartCatchSettings.show(activity));
        smartOptVal[0].setText("Autopilot");

        final TextView[] spinHeader = sliderHeader(ui, lanes, "Auto Area Spin",
            "0–" + AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M + " m", 10);
        final SeekBar spinRadiusSlider = new SeekBar(ui);
        spinRadiusSlider.setContentDescription("Auto Area Spin radius in metres");
        spinRadiusSlider.setMax(AutomationManagerPreferences.AUTO_AREA_SPIN_MAX_M);
        lanes.addView(spinRadiusSlider);

        final CheckBox spinWhileWalking = new CheckBox(ui);
        spinWhileWalking.setText("Spin while walking between activities");
        spinWhileWalking.setTextSize(12.5f);
        spinWhileWalking.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 2));
        lanes.addView(spinWhileWalking);

        final CheckBox randomize = new CheckBox(ui);
        randomize.setText(randomizeRadiusLabel(
            AutomationManager.savedAutoAreaCatchRadiusM(),
            AutomationManager.savedAutoAreaSpinRadiusM()));
        randomize.setTextSize(12.5f);
        randomize.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        lanes.addView(randomize);

        final CheckBox prioritizeCatch = new CheckBox(ui);
        prioritizeCatch.setText("Prioritize catching Pokémon when bag is full");
        prioritizeCatch.setTextSize(12.5f);
        prioritizeCatch.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        lanes.addView(prioritizeCatch);

        final LinearLayout prioritizeCatchPanel = new LinearLayout(ui);
        prioritizeCatchPanel.setOrientation(LinearLayout.VERTICAL);
        prioritizeCatchPanel.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 2), Theme.dp(ui, 2), Theme.dp(ui, 4));
        lanes.addView(prioritizeCatchPanel);

        final TextView[] bagThresholdHeader = sliderHeader(ui, prioritizeCatchPanel, "Bag full threshold",
            AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MIN + "–" + AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MAX + "%", 2);
        final SeekBar bagThresholdSlider = new SeekBar(ui);
        bagThresholdSlider.setContentDescription("Item bag fullness threshold percentage");
        bagThresholdSlider.setMax(AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MAX - AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MIN);
        prioritizeCatchPanel.addView(bagThresholdSlider);

        final TextView[] pokeReserveVal = new TextView[1];
        final TextView[] greatReserveVal = new TextView[1];
        final TextView[] ultraReserveVal = new TextView[1];
        final java.util.function.BiConsumer<String, Integer> editBallReserve = (label, which) -> {
            int current = which == 0 ? AutomationManager.prioritizeCatchReservePoke()
                : which == 1 ? AutomationManager.prioritizeCatchReserveGreat()
                : AutomationManager.prioritizeCatchReserveUltra();
            final EditText input = new EditText(ui);
            input.setSingleLine(true);
            input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            input.setHint("0–" + AutomationManagerPreferences.BALL_RESERVE_MAX);
            input.setText(Integer.toString(current));
            input.setSelection(input.getText().length());
            new AlertDialog.Builder(ui)
                .setTitle(label + " reserve limit")
                .setMessage("Resume spinning PokéStops once all ball types drop to or below their reserve limits.")
                .setView(input)
                .setPositiveButton("Save", (d, w) -> {
                    int val = current;
                    try {
                        val = Integer.parseInt(input.getText().toString().trim());
                    } catch (NumberFormatException ignored) {}
                    if (which == 0) AutomationManager.setPrioritizeCatchReservePoke(val);
                    else if (which == 1) AutomationManager.setPrioritizeCatchReserveGreat(val);
                    else AutomationManager.setPrioritizeCatchReserveUltra(val);
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .show();
        };
        AutomationDesign.subRow(ui, prioritizeCatchPanel, "Poké Ball reserve", pokeReserveVal, true, false,
            v -> editBallReserve.accept("Poké Ball", 0));
        AutomationDesign.subRow(ui, prioritizeCatchPanel, "Great Ball reserve", greatReserveVal, true, false,
            v -> editBallReserve.accept("Great Ball", 1));
        AutomationDesign.subRow(ui, prioritizeCatchPanel, "Ultra Ball reserve", ultraReserveVal, true, false,
            v -> editBallReserve.accept("Ultra Ball", 2));

        final TextView prioritizeCatchStatus = SettingsUi.text(ui, "", 12, AutomationDesign.textMuted());
        prioritizeCatchStatus.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), Theme.dp(ui, 2), Theme.dp(ui, 2));
        prioritizeCatchPanel.addView(prioritizeCatchStatus);

        final CheckBox requireBoostsForCatchClaim = new CheckBox(ui);
        requireBoostsForCatchClaim.setText("Only claim GO Pass / pass rewards with Star Piece + Lucky Egg");
        requireBoostsForCatchClaim.setTextSize(12.5f);
        requireBoostsForCatchClaim.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        lanes.addView(requireBoostsForCatchClaim);

        final TextView requireBoostsStatus = SettingsUi.text(ui, "", 12, AutomationDesign.textMuted());
        requireBoostsStatus.setPadding(Theme.dp(ui, 28), Theme.dp(ui, 2), Theme.dp(ui, 2), Theme.dp(ui, 4));
        lanes.addView(requireBoostsStatus);

        // --- 2. Walk speed (Tier-2 Card) ---
        LinearLayout walking = rules.speed.content;
        rules.speed.addSearchKeywords("walk speed randomize interval range kmh");

        final TextView[] speedHeader = sliderHeader(ui, walking, "Walk speed",
            "0–" + AutomationManagerPreferences.WALK_SPEED_MAX_KMH + " km/h", 2);
        final SeekBar speedSlider = new SeekBar(ui);
        speedSlider.setContentDescription("Global walk speed in km/h");
        speedSlider.setMax(AutomationManagerPreferences.WALK_SPEED_MAX_KMH);
        walking.addView(speedSlider);

        final CheckBox randomizeSpeed = new CheckBox(ui);
        randomizeSpeed.setText("Randomize walk speed on interval");
        randomizeSpeed.setTextSize(13f);
        randomizeSpeed.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        walking.addView(randomizeSpeed);

        final LinearLayout intervals = new LinearLayout(ui);
        intervals.setOrientation(LinearLayout.VERTICAL);
        intervals.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), Theme.dp(ui, 2), 0);
        walking.addView(intervals);

        final TextView[] rangeHeader = sliderHeader(ui, intervals, "Random speed range", "", 2);
        final WalkSpeedRange speedRange = new WalkSpeedRange(ui, rangeHeader[1]);
        intervals.addView(speedRange);

        final TextView[] intervalHeader = sliderHeader(ui, intervals, "Change speed every", "", 6);
        final SeekBar speedIntervalSlider = new SeekBar(ui);
        speedIntervalSlider.setContentDescription("Walk speed randomize interval in seconds");
        speedIntervalSlider.setMax(AutomationManagerPreferences.WALK_SPEED_INTERVAL_MAX_S - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S);
        intervals.addView(speedIntervalSlider);

        // --- 3. Controls & cooldown (Tier-2 Card) ---
        LinearLayout controlsBox = rules.controls.content;
        rules.controls.addSearchKeywords("controls cooldown pause travel action button am screen team random valor mystic instinct unset");

        final CheckBox showActionBtn = new CheckBox(ui);
        showActionBtn.setText("Show action button on screen (AM)");
        showActionBtn.setTextSize(13f);
        showActionBtn.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 4));
        controlsBox.addView(showActionBtn);

        final CheckBox pauseCooldown = new CheckBox(ui);
        pauseCooldown.setText("Pause Catch & Spin during cooldown");
        pauseCooldown.setTextSize(13f);
        pauseCooldown.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 4));
        controlsBox.addView(pauseCooldown);

        final TextView[] autoTeamVal = new TextView[1];
        AutomationDesign.subRow(ui, controlsBox, "Unassigned team", autoTeamVal, false, true, v -> {
            TrainerTeam.Mode[] modes = TrainerTeam.Mode.values();
            String[] labels = new String[modes.length];
            for (int i = 0; i < modes.length; i++) {
                labels[i] = modes[i] == TrainerTeam.Mode.RANDOM
                    ? "Random (Valor, Mystic, or Instinct)"
                    : modes[i].team() ? "Join Team " + modes[i].label : modes[i].label;
            }
            AlertDialog dlg = new AlertDialog.Builder(ui)
                .setTitle("Team for unassigned accounts")
                .setSingleChoiceItems(labels, AutomationManager.autoTeamMode().ordinal(), (d, which) -> {
                    AutomationManager.setAutoTeamMode(modes[which]);
                    d.dismiss();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .create();
            DialogLifecycle.bind(activity, dlg, () -> {});
            dlg.show();
            Theme.chrome(dlg);
        });

        // --- 4. Inventory items (Tier-2 Card: Lucky Egg, Star Piece, Incense, Daily Adventure Incense) ---
        LinearLayout itemsBox = rules.items.content;
        rules.items.addSearchKeywords("inventory items lucky egg star piece incense daily adventure boost reserve interval condition when");
        rules.items.buildContentOnOpen(() -> buildInventoryItemsSection(activity, ui, itemsBox, refreshRef));

        // --- 5. Auto-tag catches (Tier-2 Card) ---
        LinearLayout autoTagBox = rules.autoTag.content;
        rules.autoTag.addSearchKeywords("auto tag catches iv 100 90 80 shiny shadow dynamax gigantamax raid research bg background costume xxl xxs evolve cant max maxed tradable untradable special trade gym gl ul ml pvp location country");
        rules.autoTag.buildContentOnOpen(() -> buildAutoTagSection(activity, ui, autoTagBox, refreshRef));

        // --- 6. Screen overlays (Tier-2 Card: unified control center for all visual overlays) ---
        LinearLayout overlaysBox = rules.screenOverlays.content;
        rules.screenOverlays.addSearchKeywords("screen overlays display floating button joystick radius am autopilot status keep all transfer moon amoled screenshot native cooldown local time encounter count nearby opacity rewards buddy ep gym slotter feeder catch preview chance berry iv storage egg dark theme scale conceal username positions hide");
        final Runnable refreshScreenOverlays = buildScreenOverlaysSection(activity, ui, overlaysBox, refreshRef, rules.screenOverlays);

        // --- 7. AM floating bar (Tier-2 Card: configurable floating AM bar & auto-resume) ---
        LinearLayout amBarBox = rules.amBar.content;
        rules.amBar.addSearchKeywords("am floating bar button widget overlay expand collapse pill corner placement position top bottom left right shortcut strip hide scale size amoled minimal 2d map local time preset settings auto resume reconnect disconnect icons");
        rules.amBar.buildContentOnOpen(() -> buildAmFloatingBarSection(activity, ui, amBarBox, refreshRef));

        // =========================================================================
        // D. PLAN PREVIEW AND FIXED DONE BUTTON
        // =========================================================================
        final View bottomRule = AutomationDesign.divider(ui);
        root.addView(bottomRule, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1))));

        final LinearLayout bottomBar = new LinearLayout(ui);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(Theme.dp(ui, pageGutter), Theme.dp(ui, 8),
            Theme.dp(ui, pageGutter), Theme.dp(ui, 8));
        root.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout previewRow = new LinearLayout(ui);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        previewRow.setMinimumHeight(Theme.dp(ui, SettingsUi.rowMinHeight(ui)));
        previewRow.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 8));
        previewRow.setClickable(true);
        previewRow.setFocusable(true);
        previewRow.setOnClickListener(v -> ManagerPreview.show(activity));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(-1, -2);
        prevLp.bottomMargin = Theme.dp(ui, 9);
        body.addView(previewRow, prevLp);

        LinearLayout previewTexts = new LinearLayout(ui);
        previewTexts.setOrientation(LinearLayout.VERTICAL);
        final TextView previewTitle = new TextView(ui);
        previewTitle.setText("Preview plan");
        previewTitle.setTextSize(13f);
        previewTitle.setTypeface(Theme.medium());
        previewTexts.addView(previewTitle);
        final TextView previewSub = new TextView(ui);
        previewSub.setTextSize(11.5f);
        previewSub.setIncludeFontPadding(false);
        previewTexts.addView(previewSub);
        previewRow.addView(previewTexts, new LinearLayout.LayoutParams(0, -2, 1f));
        SettingsUi.Chevron previewChev = new SettingsUi.Chevron(ui);
        previewRow.addView(previewChev, new LinearLayout.LayoutParams(Theme.dp(ui, 14), Theme.dp(ui, 14)));

        final Button doneBtn = new Button(ui);
        doneBtn.setAllCaps(false);
        doneBtn.setText("Done");
        doneBtn.setTextSize(14f);
        doneBtn.setTypeface(Theme.medium());
        doneBtn.setStateListAnimator(null);
        doneBtn.setElevation(0);
        doneBtn.setMinHeight(target);
        doneBtn.setOnClickListener(v -> managerDialog.dismiss());
        bottomBar.addView(doneBtn, new LinearLayout.LayoutParams(-1, -2));

        // =========================================================================
        // STYLING & LIVE REFRESH
        // =========================================================================
        final ManagerLiveStatus liveStatus = new ManagerLiveStatus(enabled, pausePlan, skipPlan, statusDot, statusBadge, statusLog);
        final boolean[] refreshing = {false};
        final Boolean[] styledMapButton = {null};

        final Runnable applyVisuals = () -> {

            bottomRule.setBackgroundColor(AutomationDesign.tier1Stroke());
            titleTv.setTextColor(AutomationDesign.textPrimary());

            searchBar.setBackground(SettingsUi.fieldBackground(ui));
            searchInput.setBackground(null);
            searchInput.setPadding(Theme.dp(ui, 10), 0, Theme.dp(ui, 8), 0);
            helpBtn.setTextColor(AutomationDesign.textPrimary());
            helpBtn.setBackground(SettingsUi.pressable(ui));

            picker.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
            picker.setTextColor(AutomationDesign.textPrimary());
            saveBtn.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 10f)));
            saveBtn.setTextColor(AutomationDesign.teal());
            overflowBtn.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
            overflowBtn.setTextColor(AutomationDesign.textPrimary());

            statusCard.setBackground(AutomationDesign.tier1Background(ui));
            statusDivider.setBackgroundColor(AutomationDesign.tier1Stroke());
            liveStatus.applyTheme(AutomationManager.active());
            styledMapButton[0] = null;

            rules.applyTheme();

            catchModeVal[0].setTextColor(AutomationDesign.teal());
            batchHelp.setTextColor(AutomationDesign.textMuted());
            catchSpeedVal[0].setTextColor(AutomationDesign.teal());
            smartOptVal[0].setTextColor(AutomationDesign.textMuted());

            catchHeader[0].setTextColor(AutomationDesign.textPrimary());
            catchHeader[1].setTextColor(AutomationDesign.teal());
            if (catchHeader[2] != null) catchHeader[2].setTextColor(AutomationDesign.textMuted());
            spinHeader[0].setTextColor(AutomationDesign.textPrimary());
            spinHeader[1].setTextColor(AutomationDesign.teal());
            if (spinHeader[2] != null) spinHeader[2].setTextColor(AutomationDesign.textMuted());
            speedHeader[0].setTextColor(AutomationDesign.textPrimary());
            speedHeader[1].setTextColor(AutomationDesign.teal());
            if (speedHeader[2] != null) speedHeader[2].setTextColor(AutomationDesign.textMuted());
            rangeHeader[0].setTextColor(AutomationDesign.textPrimary());
            rangeHeader[1].setTextColor(AutomationDesign.teal());
            intervalHeader[0].setTextColor(AutomationDesign.textPrimary());
            intervalHeader[1].setTextColor(AutomationDesign.teal());
            bagThresholdHeader[0].setTextColor(AutomationDesign.textPrimary());
            bagThresholdHeader[1].setTextColor(AutomationDesign.teal());
            if (bagThresholdHeader[2] != null) bagThresholdHeader[2].setTextColor(AutomationDesign.textMuted());
            pokeReserveVal[0].setTextColor(AutomationDesign.teal());
            greatReserveVal[0].setTextColor(AutomationDesign.teal());
            ultraReserveVal[0].setTextColor(AutomationDesign.teal());
            prioritizeCatchStatus.setTextColor(AutomationDesign.textMuted());
            requireBoostsStatus.setTextColor(AutomationDesign.textMuted());

            AutomationDesign.styleSeekBar(radiusSlider);
            AutomationDesign.styleSeekBar(spinRadiusSlider);
            AutomationDesign.styleSeekBar(speedSlider);
            AutomationDesign.styleSeekBar(speedIntervalSlider);
            AutomationDesign.styleSeekBar(bagThresholdSlider);

            previewRow.setBackground(SettingsUi.ripple(AutomationDesign.tier1Background(ui)));
            previewTitle.setTextColor(AutomationDesign.textPrimary());
            previewSub.setTextColor(AutomationDesign.textMuted());
            doneBtn.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, false)));
            doneBtn.setTextColor(Color.WHITE);

            editor.applyTheme();
        };

        final Runnable updateLive = () -> {
            refreshing[0] = true;
            try {
                SpinManager.Usage spins = SpinManager.usage();
                if (rules.spinManager.headerToggle != null && rules.spinManager.headerToggle.isChecked() != spins.enabled) {
                    rules.spinManager.headerToggle.setChecked(spins.enabled);
                }
                if (rules.multiAccount.headerToggle != null) {
                    boolean maOn = AutomationManagerMultiAccount.enabled();
                    if (rules.multiAccount.headerToggle.isChecked() != maOn) {
                        rules.multiAccount.headerToggle.setChecked(maOn);
                    }
                    rules.multiAccount.headerToggle.setEnabled(!AutomationManagerMultiAccount.running());
                }
                rules.multiAccount.update(AutomationManagerMultiAccount.summaryLine(),
                    !AccountProfiles.globalLocation() && AutomationManagerMultiAccount.enabled(),
                    !AutomationManagerMultiAccount.enabled() && !AutomationManagerMultiAccount.running());
                ManagerLiveStatus.setText(spinCap[0], String.format(java.util.Locale.US, "%,d", spins.dailyLimit));
                ManagerLiveStatus.setText(manualSpins[0], String.format(java.util.Locale.US, "%,d", SpinManager.manualCount()));
                ManagerLiveStatus.setText(spinWeeklyCap[0], String.format(java.util.Locale.US, "%,d", spins.weeklyLimit));
                ManagerLiveStatus.setText(manualWeeklySpins[0], String.format(java.util.Locale.US, "%,d", SpinManager.weeklyManualCount()));
                String spinCounts = String.format(java.util.Locale.US,
                    "24h: %,d used · %,d remaining\n7d: %,d used · %,d remaining",
                    spins.used, spins.remaining, spins.weeklyUsed, spins.weeklyRemaining);
                spinUsage.setTextColor(AutomationDesign.textMuted());
                StringBuilder spinNote = new StringBuilder(spinCounts);
                if (!spins.enabled) spinNote.append("\nDisabled · Bypassing cap and pauses; tracking spins in background");
                if (spins.adaptive || spins.weeklyAdaptive) spinNote.append("\nAdaptive · History is incomplete");
                if (spins.enabled && !spins.pause.isEmpty()) spinNote.append("\n").append(spins.pause);
                ManagerLiveStatus.setText(spinUsage, spinNote.toString());
                rules.spinManager.update(
                    !spins.enabled ? "Disabled"
                        : spins.pause.isEmpty() ? String.format(java.util.Locale.US, "%,d left", Math.min(spins.remaining, spins.weeklyRemaining))
                        : "Paused",
                    spins.enabled && !spins.pause.isEmpty(),
                    !spins.enabled);
                State state = readEvaluatorState();
                PresetSnapshot preset = readPresetSnapshot();
                Decision decision = AutomationEvaluator.getNextAction(state, preset);
                liveStatus.refresh(state, decision);

                boolean showAm = AutomationManager.showActionButton();
                if (styledMapButton[0] == null || styledMapButton[0] != showAm) {
                    styledMapButton[0] = showAm;
                    amMapBtn.setTextColor(showAm ? AutomationDesign.teal() : AutomationDesign.textMuted());
                    amMapBtn.setBackground(showAm
                        ? SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 8f))
                        : SettingsUi.pressable(ui));
                }

                presets.refresh(picker);
                picker.setAlpha(state.active ? 0.55f : 1f);

                showActionBtn.setChecked(showAm);
                boolean batch = AutomationManager.batchCatch();
                ManagerLiveStatus.setText(catchModeVal[0], catchModes[batch ? 0 : 1]);
                ManagerLiveStatus.setText(batchHelp, batch
                    ? "Catches eligible Pokémon within your trainer’s radius in batches, nearest first."
                    : "Catches one at a time using Autopilot’s catch rules.");
                pauseCooldown.setChecked(AutomationManager.pauseDuringCooldown());
                ManagerLiveStatus.setText(autoTeamVal[0], AutomationManager.autoTeamMode().label);
                catchWhileWalking.setChecked(AutomationManager.catchWhileTraveling());
                spinWhileWalking.setChecked(AutomationManager.spinWhileTraveling());
                randomize.setChecked(AutomationManager.randomizeRadii());
                randomizeSpeed.setChecked(AutomationManager.randomizeWalkSpeed());
                intervals.setVisibility(randomizeSpeed.isChecked() ? View.VISIBLE : View.GONE);

                boolean shinyOn = ShinyScanner.managed();
                int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
                if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
                ManagerLiveStatus.setText(catchHeader[1], shinyOn && savedCatch > 0
                    ? "Paused (" + savedCatch + " m)"
                    : AutomationManagerPreferences.formatAutoAreaCatch(savedCatch));
                catchHeader[1].setTextColor(shinyOn && savedCatch > 0 ? AutomationDesign.amber() : AutomationDesign.teal());
                radiusSlider.setAlpha(shinyOn ? 0.45f : 1f);
                shinyConflictBanner.setVisibility(shinyOn && savedCatch > 0 ? View.VISIBLE : View.GONE);

                int speedIdx = SmartCatchSettings.speedIndex(AutomationManager.smartCatchSpeed());
                catchSpeedRow.setVisibility(batch ? View.GONE : View.VISIBLE);
                smartOptionsRow.setVisibility(batch ? View.GONE : View.VISIBLE);
                ManagerLiveStatus.setText(catchSpeedVal[0], SmartCatchSettings.SPEED_NAMES[speedIdx]);

                int savedSpin = AutomationManager.savedAutoAreaSpinRadiusM();
                if (spinRadiusSlider.getProgress() != savedSpin) spinRadiusSlider.setProgress(savedSpin);
                ManagerLiveStatus.setText(spinHeader[1], AutomationManagerPreferences.formatAutoAreaSpin(savedSpin));
                ManagerLiveStatus.setText(randomize, randomizeRadiusLabel(savedCatch, savedSpin));

                boolean prioOn = AutomationManager.prioritizeCatchEnabled();
                prioritizeCatch.setChecked(prioOn);
                prioritizeCatchPanel.setVisibility(prioOn ? View.VISIBLE : View.GONE);
                int bagPct = AutomationManager.prioritizeCatchBagPercent();
                int bagPctProg = bagPct - AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MIN;
                if (bagThresholdSlider.getProgress() != bagPctProg) bagThresholdSlider.setProgress(bagPctProg);
                ManagerLiveStatus.setText(bagThresholdHeader[1], bagPct + "%");
                ManagerLiveStatus.setText(pokeReserveVal[0], Integer.toString(AutomationManager.prioritizeCatchReservePoke()));
                ManagerLiveStatus.setText(greatReserveVal[0], Integer.toString(AutomationManager.prioritizeCatchReserveGreat()));
                ManagerLiveStatus.setText(ultraReserveVal[0], Integer.toString(AutomationManager.prioritizeCatchReserveUltra()));
                ManagerLiveStatus.setText(prioritizeCatchStatus, AutomationManager.prioritizeCatchStatus());
                boolean boostGateOn = AutomationManager.requireBoostsForCatchAndClaim();
                requireBoostsForCatchClaim.setChecked(boostGateOn);
                ManagerLiveStatus.setText(requireBoostsStatus, Control.boostGateStatus());

                int savedSpeed = AutomationManager.savedWalkSpeedKmh();
                if (speedSlider.getProgress() != savedSpeed) speedSlider.setProgress(savedSpeed);
                ManagerLiveStatus.setText(speedHeader[1], AutomationManagerPreferences.formatWalkSpeed(savedSpeed));

                int rMin = AutomationManager.walkSpeedRandomMinKmh();
                int rMax = AutomationManager.walkSpeedRandomMaxKmh();
                int rInt = AutomationManager.walkSpeedIntervalS();
                speedRange.refresh(rMin, rMax);
                int intervalProgress = rInt - AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
                if (speedIntervalSlider.getProgress() != intervalProgress) speedIntervalSlider.setProgress(intervalProgress);
                ManagerLiveStatus.setText(intervalHeader[1], rInt + " s");

                rules.refresh();
                rules.refreshVisibleDetails();
                ManagerLiveStatus.setText(previewSub, buildPreviewLine(preset.steps, decision));

                if (state.active && state.awaitingPois) {
                    Control.leaseMapPoi();
                    AutomationManager.onPresetPois(ManagerPois.current().points);
                }
            } finally {
                refreshing[0] = false;
            }
        };
        final Runnable update = () -> {
            refreshScreenOverlays.run();
            updateLive.run();
            editor.refresh();
        };
        refreshRef[0] = update;
        editor.setUpdate(update);

        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                clearSearch.setVisibility(s == null || s.length() == 0 ? View.GONE : View.VISIBLE);
                if (s == null || s.toString().trim().isEmpty()) rules.resetTempFilter();
                else rules.filter(s.toString());
            }
            public void afterTextChanged(Editable s) {}
        });
        helpBtn.setOnClickListener(v -> showHelpDialog(activity, ui));
        amMapBtn.setOnClickListener(v -> {
            AutomationManager.setShowActionButton(!AutomationManager.showActionButton());
            update.run();
        });

        picker.setOnClickListener(v -> presets.open(picker, update));
        saveBtn.setOnClickListener(v -> presets.saveAs(activity, ui, update));
        overflowBtn.setOnClickListener(v -> presets.openOverflow(overflowBtn, activity, ui, update));
        pausePlan.setOnClickListener(v -> {
            if (AutomationManagerMultiAccount.awaitingResume()) AutomationManagerMultiAccount.resumeCurrentVisit();
            else AutomationManager.togglePause();
            update.run();
        });
        skipPlan.setOnClickListener(v -> { AutomationManager.skipActivity(); update.run(); });
        enabled.setOnClickListener(v -> {
            if (refreshing[0]) return;
            if (AutomationManagerMultiAccount.running()) {
                AutomationManagerMultiAccount.stop();
                update.run();
                return;
            }
            boolean checked = !AutomationManager.active();
            if (checked && (resumeSavedActivity() || startMultiAccountIfEnabled(ui))) {
                update.run();
                return;
            }
            AutomationManager.setPresetEnabled(checked, checked ? ManagerPois.current().points : null);
            update.run();
        });
        if (rules.multiAccount.headerToggle != null) {
            rules.multiAccount.headerToggle.setOnCheckedChangeListener((v, checked) -> {
                if (refreshing[0] || AutomationManagerMultiAccount.running()) return;
                AutomationManagerMultiAccount.setEnabled(checked);
                update.run();
            });
        }
        if (rules.spinManager.headerToggle != null) {
            rules.spinManager.headerToggle.setOnCheckedChangeListener((v, checked) -> {
                if (refreshing[0]) return;
                if (!SpinManager.setEnabled(checked)) {
                    android.widget.Toast.makeText(ui, "Could not update Spin Manager", android.widget.Toast.LENGTH_SHORT).show();
                }
                update.run();
            });
        }
        showActionBtn.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setShowActionButton(checked);
            update.run();
        });
        catchWhileWalking.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setCatchWhileTraveling(checked);
            update.run();
        });
        spinWhileWalking.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setSpinWhileTraveling(checked);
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
        prioritizeCatch.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setPrioritizeCatchEnabled(checked);
            update.run();
        });
        requireBoostsForCatchClaim.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setRequireBoostsForCatchAndClaim(checked);
            update.run();
        });
        bagThresholdSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int pct = progress + AutomationManagerPreferences.PRIORITIZE_CATCH_BAG_PCT_MIN;
                bagThresholdHeader[1].setText(pct + "%");
                if (fromUser && !refreshing[0]) AutomationManager.setPrioritizeCatchBagPercent(pct);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });
        randomizeSpeed.setOnCheckedChangeListener((v, checked) -> {
            if (refreshing[0]) return;
            AutomationManager.setRandomizeWalkSpeed(checked);
            update.run();
        });
        speedSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                speedHeader[1].setText(AutomationManagerPreferences.formatWalkSpeed(progress));
                if (fromUser && !refreshing[0]) AutomationManager.setWalkSpeedKmh(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });
        speedIntervalSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                int seconds = progress + AutomationManagerPreferences.WALK_SPEED_INTERVAL_MIN_S;
                intervalHeader[1].setText(seconds + " s");
                if (fromUser && !refreshing[0]) AutomationManager.setWalkSpeedIntervalS(seconds);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });
        radiusSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                catchHeader[1].setText(AutomationManagerPreferences.formatAutoAreaCatch(progress));
                ManagerLiveStatus.setText(randomize, randomizeRadiusLabel(progress, spinRadiusSlider.getProgress()));
                if (fromUser && !refreshing[0]) AutomationManager.setAutoAreaCatchRadiusM(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });
        spinRadiusSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                spinHeader[1].setText(AutomationManagerPreferences.formatAutoAreaSpin(progress));
                ManagerLiveStatus.setText(randomize, randomizeRadiusLabel(radiusSlider.getProgress(), progress));
                if (fromUser && !refreshing[0]) AutomationManager.setAutoAreaSpinRadiusM(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });

        FrameLayout frame = new FrameLayout(ui);
        int maxWidth = Math.min(config.screenWidthDp, SettingsUi.contentMaxDp(ui));
        int pageWidth = maxWidth > 0 && maxWidth < config.screenWidthDp ? Theme.dp(ui, maxWidth) : -1;
        frame.addView(root, new FrameLayout.LayoutParams(pageWidth, -1, Gravity.CENTER_HORIZONTAL));
        managerDialog.setContentView(frame);
        root.setFocusableInTouchMode(true);
        root.requestFocus();

        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable refresh = new Runnable() {
            public void run() {
                if (managerDialog.isShowing()) {
                    updateLive.run();
                    editor.refresh();
                    handler.postDelayed(this, 1000);
                }
            }
        };
        final android.view.ViewTreeObserver.OnWindowFocusChangeListener focusChanged = hasFocus -> {
            if (hasFocus) update.run();
        };
        DialogLifecycle.bind(activity, managerDialog, () -> {
            handler.removeCallbacks(refresh);
            root.getViewTreeObserver().removeOnWindowFocusChangeListener(focusChanged);
        });
        managerDialog.setOnShowListener(d -> {
            Theme.style(root);
            applyVisuals.run();
            Window window = managerDialog.getWindow();
            if (window != null) {
                window.setLayout(-1, -1);
                window.clearFlags(WindowManager.LayoutParams.FLAG_DIM_BEHIND);
                window.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE
                    | WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_HIDDEN);
                Theme.card(managerDialog);
                SettingsUi.systemBars(window, !Theme.dark());
            }
            update.run();
            root.getViewTreeObserver().addOnWindowFocusChangeListener(focusChanged);
            handler.postDelayed(refresh, 1000);
        });
        managerDialog.show();
    }
}
