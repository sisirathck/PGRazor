package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Color;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.Window;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import dev.pgrazor.AutomationEvaluator.Decision;
import dev.pgrazor.AutomationEvaluator.PresetSnapshot;
import dev.pgrazor.AutomationEvaluator.State;
import dev.pgrazor.AutomationManagerPlan.Step;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Date;
import java.util.List;
import java.util.Locale;

/**
 * Automation Manager control center using PGRazor's 3-tier dark-slate &amp; teal design system
 * (with matching Light theme tokens). Contains only implemented features.
 */
public final class AutomationManagerDialog {
    private AutomationManagerDialog() {}

    /** Helper for a clean slider header: left label + optional range hint + right teal readout. */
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
            ShinyScanner.enabled(),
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
            + "• Tap ⧉ to duplicate a step right below it.\n"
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
        LinearLayout transfer = AutomationDesign.subRow(ui, container, "Smart Item Transfer", status, false, true,
            v -> SmartItemsDialog.show(activity, ui, refreshRef[0]));
        refreshers.add(() -> {
            if (container.getVisibility() == View.VISIBLE) Control.requestItemCatalog();
            SmartItems data = Control.inventory;
            status[0].setText(!data.enabled ? "Off" : data.smart ? "On" : "Fixed");
            status[0].setTextColor(data.enabled ? AutomationDesign.teal() : AutomationDesign.textMuted());
            transfer.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 9f)));
        });

        for (int idx = 0; idx < all.length; idx++) {
            final AutomationManagerPreferences.BoostItem item = all[idx];
            final String expandKey = "item/" + item.id;

            final LinearLayout card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-1, -2);
            clp.topMargin = Theme.dp(ui, 7);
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
            titleTv.setSingleLine(true);
            titleTv.setEllipsize(TextUtils.TruncateAt.END);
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
            final LinearLayout condRow = AutomationDesign.subRow(ui, body, "When to use", condVal, false, true, v -> {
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
            ((LinearLayout.LayoutParams) condRow.getLayoutParams()).topMargin = 0;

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
            final LinearLayout resRow;
            if (item.hasReserve) {
                resRow = AutomationDesign.subRow(ui, body, "Reserve in bag", resVal, false, true, v -> {
                    SmartItemsDialog.reserve(activity, ui, item, refreshRef[0], () -> {
                    int cur = AutomationManager.boostReserve(item);
                    promptBoostNumber(activity, ui, item.label + " · Reserve",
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
                resRow = AutomationDesign.subRow(ui, body, "Reserve", resVal, false, false, null);
                resVal[0].setText("1 free / day");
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

                card.setBackground(AutomationDesign.card(ui,
                    AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 9f));
                head.setBackground(Theme.rowRipple(ui));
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
                if (!item.hasReserve) noteTv.setText("Once daily · shared with EZ Dailies");
                noteTv.setTextColor(on ? AutomationDesign.teal() : AutomationDesign.textMuted());

                condRow.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                    AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 8f)));
                intRow.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                    AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 8f)));
                resRow.setBackground(item.hasReserve
                    ? SettingsUi.ripple(AutomationDesign.card(ui,
                        AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 8f))
                    : AutomationDesign.card(ui,
                        AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke(), 8f));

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
            enableSwitch.setOnCheckedChangeListener((btn, checked) -> {
                if (syncing[0]) return;
                AutomationManager.setBoostEnabled(item, checked);
                paint.run();
                if (refreshRef[0] != null) refreshRef[0].run();
            });
            refreshers.add(paint);
        }

        return () -> {
            for (Runnable r : refreshers) r.run();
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

    private static void promptBoostNumber(Activity activity, Context ui, String title, String message,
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

    public static void show(Activity activity) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return;
        final Context ui = Theme.wrap(activity);
        final AlertDialog[] dialogRef = new AlertDialog[1];

        // Tier-0 root shell: Sticky Top Header + Scrollable Middle + Sticky Bottom Bar
        final LinearLayout root = new LinearLayout(ui);
        root.setOrientation(LinearLayout.VERTICAL);

        // =========================================================================
        // A. STICKY TOP HEADER
        // =========================================================================
        final LinearLayout topHeader = new LinearLayout(ui);
        topHeader.setOrientation(LinearLayout.VERTICAL);
        topHeader.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 12), Theme.dp(ui, 14), Theme.dp(ui, 10));
        root.addView(topHeader, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout titleRow = new LinearLayout(ui);
        titleRow.setOrientation(LinearLayout.HORIZONTAL);
        titleRow.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams trp = new LinearLayout.LayoutParams(-1, -2);
        trp.bottomMargin = Theme.dp(ui, 9);
        topHeader.addView(titleRow, trp);

        TextView titleTv = new TextView(ui);
        titleTv.setText("Automation Manager");
        titleTv.setTextSize(18f);
        titleTv.setTypeface(Theme.medium());
        titleTv.setSingleLine(true);
        titleTv.setEllipsize(TextUtils.TruncateAt.END);
        titleRow.addView(titleTv, new LinearLayout.LayoutParams(0, -2, 1f));

        final TextView searchBtn = headerChip(ui, "⌕", "Search settings");
        LinearLayout.LayoutParams sblp = new LinearLayout.LayoutParams(-2, -2);
        sblp.leftMargin = Theme.dp(ui, 6);
        titleRow.addView(searchBtn, sblp);

        final TextView helpBtn = headerChip(ui, "?", "Help");
        LinearLayout.LayoutParams hblp = new LinearLayout.LayoutParams(-2, -2);
        hblp.leftMargin = Theme.dp(ui, 6);
        titleRow.addView(helpBtn, hblp);

        final TextView amMapBtn = headerChip(ui, "AM", "Show or hide action button on map");
        LinearLayout.LayoutParams amlp = new LinearLayout.LayoutParams(-2, -2);
        amlp.leftMargin = Theme.dp(ui, 6);
        titleRow.addView(amMapBtn, amlp);

        final EditText searchInput = new EditText(ui);
        searchInput.setSingleLine(true);
        searchInput.setHint("Search global settings…");
        searchInput.setTextSize(13f);
        searchInput.setVisibility(View.GONE);
        LinearLayout.LayoutParams silp = new LinearLayout.LayoutParams(-1, -2);
        silp.bottomMargin = Theme.dp(ui, 8);
        topHeader.addView(searchInput, silp);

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
        picker.setSingleLine(true);
        picker.setEllipsize(TextUtils.TruncateAt.END);
        picker.setTextSize(13f);
        picker.setTypeface(Theme.medium());
        picker.setPadding(Theme.dp(ui, 12), 0, Theme.dp(ui, 12), 0);
        picker.setStateListAnimator(null);
        picker.setElevation(0);
        LinearLayout.LayoutParams pickerLp = new LinearLayout.LayoutParams(0, Theme.dp(ui, 40), 1f);
        pickerLp.rightMargin = Theme.dp(ui, 7);
        presetRow.addView(picker, pickerLp);

        final Button saveBtn = new Button(ui);
        saveBtn.setAllCaps(false);
        saveBtn.setText("Save");
        saveBtn.setSingleLine(true);
        saveBtn.setTextSize(12.5f);
        saveBtn.setTypeface(Theme.medium());
        saveBtn.setPadding(Theme.dp(ui, 12), 0, Theme.dp(ui, 12), 0);
        saveBtn.setStateListAnimator(null);
        saveBtn.setElevation(0);
        LinearLayout.LayoutParams saveLp = new LinearLayout.LayoutParams(-2, Theme.dp(ui, 40));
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
        presetRow.addView(overflowBtn, new LinearLayout.LayoutParams(Theme.dp(ui, 40), Theme.dp(ui, 40)));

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
        statusBadge.setSingleLine(true);
        statusBadge.setEllipsize(TextUtils.TruncateAt.END);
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
        console.setOnTouchListener((v, event) -> {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN
                    && (v.canScrollVertically(1) || v.canScrollVertically(-1))) {
                v.getParent().requestDisallowInterceptTouchEvent(true);
            }
            return false;
        });
        statusCard.addView(console, -1, Theme.dp(ui, 54));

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
        topHeader.addView(enabled, new LinearLayout.LayoutParams(-1, -2));

        final View headerRule = AutomationDesign.divider(ui);
        root.addView(headerRule, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1))));

        // =========================================================================
        // B & C. SCROLLABLE MIDDLE BODY (GLOBAL SETTINGS + ACTIVITIES)
        // =========================================================================
        final ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        final LinearLayout body = new LinearLayout(ui);
        body.setOrientation(LinearLayout.VERTICAL);
        body.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12));
        scroll.addView(body);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1f));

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
                final int[] presets = {0, 1, 2, 3, 5, 10};
                String[] labels = {
                    "∞   Unlimited (0 — repeat until stopped)",
                    "1×  Once",
                    "2×  2 times",
                    "3×  3 times",
                    "5×  5 times",
                    "10× 10 times",
                    "Custom number (0–999)…"
                };
                int cur = AutomationManager.planCycles();
                int sel = -1;
                for (int i = 0; i < presets.length; i++) if (presets[i] == cur) sel = i;
                AlertDialog dlg = new AlertDialog.Builder(ui)
                    .setTitle("Repeat full plan")
                    .setSingleChoiceItems(labels, sel, (d, which) -> {
                        d.dismiss();
                        if (which < presets.length) {
                            AutomationManager.setPlanCycles(presets[which]);
                            if (refreshRef[0] != null) refreshRef[0].run();
                        } else {
                            promptBoostNumber(activity, ui, "Repeat full plan (cycles)",
                                "Run all activities in order this many times. Enter 0 for unlimited (max 999).",
                                cur, 0, 999, n -> {
                                    AutomationManager.setPlanCycles(n);
                                    if (refreshRef[0] != null) refreshRef[0].run();
                                });
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .create();
                DialogLifecycle.bind(activity, dlg, () -> {});
                dlg.show();
                Theme.chrome(dlg);
            });
        final ManagerActivities editor = new ManagerActivities(activity, rules.activities.content);
        editorRef[0] = editor;

        // --- 1. Catch & spin (Tier-2 Card) ---
        LinearLayout lanes = rules.area.content;
        rules.area.addSearchKeywords("catch spin batch smart autopilot area radius speed randomize");

        final String[] catchModes = {"Batch Catch", "Smart Catch"};
        final TextView[] catchModeVal = new TextView[1];
        final LinearLayout catchModeRow = AutomationDesign.subRow(ui, lanes, "Catch mode", catchModeVal, true, false,
            v -> new AlertDialog.Builder(ui)
                .setTitle("AM catch mode")
                .setSingleChoiceItems(catchModes, AutomationManager.batchCatch() ? 0 : 1, (dialog, choice) -> {
                    AutomationManager.setBatchCatch(choice == 0);
                    dialog.dismiss();
                    if (refreshRef[0] != null) refreshRef[0].run();
                })
                .setNegativeButton("Cancel", null)
                .show());
        ((LinearLayout.LayoutParams) catchModeRow.getLayoutParams()).topMargin = 0;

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

        // Passive warning only — Shiny Scanner stays a separate standalone feature.
        final LinearLayout shinyConflictBanner = AutomationDesign.amberBanner(ui,
            "Shiny Scanner is ON externally — Auto Area Catch is suspended. Tap to open Shiny Scanner.");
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

        final CheckBox randomize = new CheckBox(ui);
        randomize.setText("Roll a new radius per attempt (Catch 15–50 m, Spin 15–80 m)");
        randomize.setTextSize(12.5f);
        randomize.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), 0, Theme.dp(ui, 2));
        lanes.addView(randomize);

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
        rules.controls.addSearchKeywords("controls cooldown pause travel action button am screen");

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

        final CheckBox travelCatchSpin = new CheckBox(ui);
        travelCatchSpin.setText("Catch & Spin while traveling");
        travelCatchSpin.setTextSize(13f);
        travelCatchSpin.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 4), 0, Theme.dp(ui, 2));
        controlsBox.addView(travelCatchSpin);

        // --- 4. Inventory items (Tier-2 Card: Lucky Egg, Star Piece, Incense, Daily Adventure Incense) ---
        LinearLayout itemsBox = rules.items.content;
        rules.items.addSearchKeywords("inventory items lucky egg star piece incense daily adventure boost reserve interval condition when");
        final Runnable buildInventoryItems = buildInventoryItemsSection(activity, ui, itemsBox, refreshRef);

        // =========================================================================
        // D. STICKY BOTTOM BAR (PREVIEW PLAN ROW + DONE BUTTON)
        // =========================================================================
        final View bottomRule = AutomationDesign.divider(ui);
        root.addView(bottomRule, new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1))));

        final LinearLayout bottomBar = new LinearLayout(ui);
        bottomBar.setOrientation(LinearLayout.VERTICAL);
        bottomBar.setPadding(Theme.dp(ui, 14), Theme.dp(ui, 10), Theme.dp(ui, 14), Theme.dp(ui, 12));
        root.addView(bottomBar, new LinearLayout.LayoutParams(-1, -2));

        final LinearLayout previewRow = new LinearLayout(ui);
        previewRow.setOrientation(LinearLayout.HORIZONTAL);
        previewRow.setGravity(Gravity.CENTER_VERTICAL);
        previewRow.setMinimumHeight(Theme.dp(ui, 44));
        previewRow.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 8));
        previewRow.setClickable(true);
        previewRow.setFocusable(true);
        previewRow.setOnClickListener(v -> ManagerPreview.show(activity));
        LinearLayout.LayoutParams prevLp = new LinearLayout.LayoutParams(-1, -2);
        prevLp.bottomMargin = Theme.dp(ui, 9);
        bottomBar.addView(previewRow, prevLp);

        LinearLayout previewTexts = new LinearLayout(ui);
        previewTexts.setOrientation(LinearLayout.VERTICAL);
        final TextView previewTitle = new TextView(ui);
        previewTitle.setText("Preview plan");
        previewTitle.setTextSize(13f);
        previewTitle.setTypeface(Theme.medium());
        previewTexts.addView(previewTitle);
        final TextView previewSub = new TextView(ui);
        previewSub.setTextSize(11.5f);
        previewSub.setSingleLine(true);
        previewSub.setEllipsize(TextUtils.TruncateAt.END);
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
        doneBtn.setMinHeight(Theme.dp(ui, 44));
        doneBtn.setOnClickListener(v -> {
            if (dialogRef[0] != null) dialogRef[0].dismiss();
        });
        bottomBar.addView(doneBtn, new LinearLayout.LayoutParams(-1, Theme.dp(ui, 44)));

        // =========================================================================
        // STYLING & LIVE REFRESH
        // =========================================================================
        final ArrayDeque<String> history = new ArrayDeque<>();
        final String[] previous = {null};
        final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
        final boolean[] styledOnce = {false};

        final Runnable applyVisuals = () -> {
            root.setBackgroundColor(AutomationDesign.tier0Canvas());
            topHeader.setBackgroundColor(AutomationDesign.tier0Canvas());
            bottomBar.setBackgroundColor(AutomationDesign.tier0Canvas());
            headerRule.setBackgroundColor(AutomationDesign.tier1Stroke());
            bottomRule.setBackgroundColor(AutomationDesign.tier1Stroke());
            titleTv.setTextColor(AutomationDesign.textPrimary());

            searchBtn.setTextColor(AutomationDesign.textPrimary());
            searchBtn.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
            helpBtn.setTextColor(AutomationDesign.textPrimary());
            helpBtn.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));

            picker.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
            picker.setTextColor(AutomationDesign.textPrimary());
            saveBtn.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 10f)));
            saveBtn.setTextColor(AutomationDesign.teal());
            overflowBtn.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
            overflowBtn.setTextColor(AutomationDesign.textPrimary());

            statusCard.setBackground(AutomationDesign.tier1Background(ui));
            statusDivider.setBackgroundColor(AutomationDesign.tier1Stroke());
            statusLog.setTypeface(Theme.mono());
            statusLog.setTextColor(AutomationDesign.dark() ? 0xFFB7F5D5 : 0xFF0F5C43);

            rules.applyTheme();

            catchModeRow.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 8f)));
            catchModeVal[0].setTextColor(AutomationDesign.teal());
            batchHelp.setTextColor(AutomationDesign.textMuted());
            catchSpeedRow.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 8f)));
            catchSpeedVal[0].setTextColor(AutomationDesign.teal());
            smartOptionsRow.setBackground(SettingsUi.ripple(AutomationDesign.card(ui,
                AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 8f)));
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

            AutomationDesign.styleSeekBar(radiusSlider);
            AutomationDesign.styleSeekBar(spinRadiusSlider);
            AutomationDesign.styleSeekBar(speedSlider);
            AutomationDesign.styleSeekBar(speedIntervalSlider);
            buildInventoryItems.run();

            previewRow.setBackground(SettingsUi.ripple(AutomationDesign.tier1Background(ui)));
            previewTitle.setTextColor(AutomationDesign.textPrimary());
            previewSub.setTextColor(AutomationDesign.textMuted());
            doneBtn.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, false)));
            doneBtn.setTextColor(Color.WHITE);

            if (styledOnce[0]) editor.applyTheme();
            styledOnce[0] = true;
        };

        final boolean[] refreshing = {false};
        final Runnable update = new Runnable() { public void run() {
            refreshing[0] = true;
            boolean running = AutomationManager.active();
            Decision decision = AutomationEvaluator.getNextAction(readEvaluatorState(), readPresetSnapshot());

            String action = AutomationManager.liveAction();
            enabled.setText(running ? "■   Stop plan" : "▶   Start plan");
            enabled.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, running)));
            enabled.setTextColor(Color.WHITE);

            statusDot.setColor(running ? AutomationDesign.success()
                : !decision.warnings.isEmpty() ? AutomationDesign.amber()
                : AutomationDesign.textMuted());
            statusBadge.setText(running ? action : action.isEmpty() ? decision.action : action);
            statusBadge.setTextColor(running ? AutomationDesign.success()
                : !decision.warnings.isEmpty() ? AutomationDesign.amber()
                : AutomationDesign.textPrimary());


            boolean showAm = AutomationManager.showActionButton();
            amMapBtn.setTextColor(showAm ? AutomationDesign.teal() : AutomationDesign.textMuted());
            amMapBtn.setBackground(showAm
                ? SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 8f))
                : SettingsUi.ripple(AutomationDesign.tier2Background(ui)));

            presets.refresh(picker);
            picker.setText(picker.getText() + "   ▾");
            picker.setAlpha(running ? 0.55f : 1f);

            showActionBtn.setChecked(showAm);
            boolean batch = AutomationManager.batchCatch();
            catchModeVal[0].setText(catchModes[batch ? 0 : 1]);
            batchHelp.setText(batch
                ? "Catches one Pokémon with Smart Catch, then nearby Pokémon inside the radius."
                : "Catches one at a time using Autopilot’s catch rules.");
            pauseCooldown.setChecked(AutomationManager.pauseDuringCooldown());
            travelCatchSpin.setChecked(AutomationManager.catchAndSpinWhileTraveling());
            randomize.setChecked(AutomationManager.randomizeRadii());
            randomizeSpeed.setChecked(AutomationManager.randomizeWalkSpeed());
            intervals.setVisibility(randomizeSpeed.isChecked() ? View.VISIBLE : View.GONE);

            boolean shinyOn = ShinyScanner.enabled();
            int savedCatch = AutomationManager.savedAutoAreaCatchRadiusM();
            if (radiusSlider.getProgress() != savedCatch) radiusSlider.setProgress(savedCatch);
            catchHeader[1].setText(shinyOn && savedCatch > 0
                ? "Paused (" + savedCatch + " m)"
                : AutomationManagerPreferences.formatAutoAreaCatch(savedCatch));
            catchHeader[1].setTextColor(shinyOn && savedCatch > 0 ? AutomationDesign.amber() : AutomationDesign.teal());
            radiusSlider.setAlpha(shinyOn ? 0.45f : 1f);
            shinyConflictBanner.setVisibility(shinyOn && savedCatch > 0 ? View.VISIBLE : View.GONE);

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
            buildInventoryItems.run();
            editor.refresh(this);
            previewSub.setText(buildPreviewLine(AutomationManager.activities(), decision));

            if (running && AutomationManager.awaitingPresetPois()) {
                Control.leaseMapPoi();
                AutomationManager.onPresetPois(ManagerPois.current().points);
            }

            StringBuilder state = new StringBuilder();
            state.append(running ? (AutomationManager.breaking() ? "Break" : action)
                : action.isEmpty() ? decision.action : action);
            String upNext = AutomationManager.nextActivityTitle();
            if (running && !upNext.isEmpty()) state.append('\n').append("Next  ·  ").append(upNext);
            if (!decision.reason.isEmpty()) state.append('\n').append(decision.reason);
            if (!decision.blockedBy.isEmpty()) state.append("  [").append(decision.blockedBy).append(']');
            for (String w : decision.warnings) state.append('\n').append("⚠ ").append(w);
            if (running && Control.vgpEnabled() && !action.equals(Control.vgpStatus())) {
                state.append('\n').append(Control.vgpStatus());
            }
            String stateStr = state.toString();
            if (!stateStr.equals(previous[0])) {
                previous[0] = stateStr;
                history.addFirst(clock.format(new Date()) + "  " + stateStr);
                if (history.size() > 30) history.removeLast();
                statusLog.setText(TextUtils.join("\n\n", history));
            }
            refreshing[0] = false;
        }};
        refreshRef[0] = update;

        searchBtn.setOnClickListener(v -> {
            boolean show = searchInput.getVisibility() != View.VISIBLE;
            searchInput.setVisibility(show ? View.VISIBLE : View.GONE);
            if (!show) {
                searchInput.setText("");
                rules.resetTempFilter();
            } else {
                searchInput.requestFocus();
            }
        });
        searchInput.addTextChangedListener(new TextWatcher() {
            public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
            public void onTextChanged(CharSequence s, int st, int b, int c) {
                rules.filter(s == null ? "" : s.toString());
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
        enabled.setOnClickListener(v -> {
            if (refreshing[0]) return;
            boolean checked = !AutomationManager.active();
            AutomationManager.setPresetEnabled(checked, checked ? ManagerPois.current().points : null);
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
                if (fromUser && !refreshing[0]) AutomationManager.setAutoAreaCatchRadiusM(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });
        spinRadiusSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                spinHeader[1].setText(AutomationManagerPreferences.formatAutoAreaSpin(progress));
                if (fromUser && !refreshing[0]) AutomationManager.setAutoAreaSpinRadiusM(progress);
            }
            public void onStartTrackingTouch(SeekBar seekBar) {}
            public void onStopTrackingTouch(SeekBar seekBar) { if (!refreshing[0]) update.run(); }
        });

        update.run();

        final AlertDialog dialog = new AlertDialog.Builder(ui)
            .setView(root)
            .create();
        dialogRef[0] = dialog;

        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable refresh = new Runnable() {
            public void run() {
                if (dialog.isShowing()) {
                    update.run();
                    handler.postDelayed(this, 1000);
                }
            }
        };
        DialogLifecycle.bind(activity, dialog, () -> handler.removeCallbacks(refresh));
        dialog.setOnShowListener(d -> {
            Theme.style(root);
            Theme.chrome(dialog);
            applyVisuals.run();
            Window w = dialog.getWindow();
            if (w != null) {
                w.setBackgroundDrawable(AutomationDesign.card(ui,
                    AutomationDesign.tier0Canvas(), AutomationDesign.tier1Stroke(), 16f));
                int maxH = Math.round(ui.getResources().getDisplayMetrics().heightPixels * 0.90f);
                int maxW = Math.round(ui.getResources().getDisplayMetrics().widthPixels * 0.95f);
                w.setLayout(maxW, maxH);
            }
            handler.post(refresh);
        });
        dialog.show();
    }
}
