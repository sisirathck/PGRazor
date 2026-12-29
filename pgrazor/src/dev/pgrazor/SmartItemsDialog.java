package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.InputType;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.RadioButton;
import android.widget.RadioGroup;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.IntConsumer;

final class SmartItemsDialog {
    private final Activity activity;
    private final Context ui;
    private SmartItems draft = Control.inventory.copy();
    private final SmartItems original = Control.inventory;
    private final Runnable refresh;
    private final LinearLayout root;
    private final AlertDialog dialog;
    private final TextView[] groups = new TextView[SmartItems.GROUP_NAMES.length];
    private final boolean[] expanded = new boolean[SmartItems.GROUP_NAMES.length];
    private final List<SmartItems.ItemDef> items = new ArrayList<>();
    private final List<TextView> itemLabels = new ArrayList<>();
    private TextView summary, target, minimum, maximum, preset;
    private ProgressBar bar;
    private int builtItemCount = -1;

    static void show(Activity activity, Context ui, Runnable refresh) {
        new SmartItemsDialog(activity, ui, refresh);
    }

    private SmartItemsDialog(Activity activity, Context ui, Runnable refresh) {
        this.activity = activity;
        this.ui = ui;
        this.refresh = refresh;
        ScrollView scroll = new ScrollView(ui);
        root = column(ui);
        root.setPadding(0, 0, 0, Theme.dp(ui, 12));
        scroll.addView(root);
        dialog = new AlertDialog.Builder(ui).setTitle("Item transfer rules").setView(scroll)
            .setNegativeButton("Cancel", null).setNeutralButton("Reset", null)
            .setPositiveButton("Save & apply", null).create();
        DialogLifecycle.bind(activity, dialog, () -> root.removeCallbacks(poll));
        dialog.show();
        Theme.chrome(dialog);
        root.post(() -> {
            Button save = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            save.setSingleLine(false);
            save.setMaxLines(2);
            save.setEllipsize(null);
            save.setPadding(Theme.dp(ui, 4), 0, Theme.dp(ui, 4), 0);
        });
        dialog.getButton(-3).setOnClickListener(v -> {
            draft = new SmartItems();
            build();
        });
        dialog.getButton(-1).setOnClickListener(v -> {
            if (original != Control.inventory) {
                dialog.dismiss();
                return;
            }
            Control.inventory = draft.copy();
            Control.saveSettings();
            dialog.dismiss();
            if (refresh != null) refresh.run();
        });
        build();
        poll.run();
    }

    private List<SmartItems.ItemDef> collectItems() {
        Map<Integer, SmartItems.ItemDef> merged = new LinkedHashMap<>();
        for (SmartItems.ItemDef def : SmartItems.CATALOG) merged.put(def.id, def);
        String catalog = Control.itemCatalog();
        if (catalog != null && !catalog.isEmpty()) {
            for (String row : catalog.split("\n")) {
                String[] parts = row.split("\\|", -1);
                if (parts.length != 3) continue;
                try {
                    int id = Integer.parseInt(parts[0].trim());
                    String name = parts[1].trim();
                    if (id > 0 && !merged.containsKey(id))
                        merged.put(id, new SmartItems.ItemDef(id, name.isEmpty() ? "Item " + id : name, SmartItems.GROUP_OTHER, true));
                } catch (NumberFormatException ignored) {}
            }
        }
        for (Integer id : draft.rules.keySet()) {
            if (id > 0 && !merged.containsKey(id))
                merged.put(id, new SmartItems.ItemDef(id, "Item " + id, SmartItems.GROUP_OTHER, true));
        }
        return new ArrayList<>(merged.values());
    }

    private final Runnable poll = new Runnable() {
        public void run() {
            if (!dialog.isShowing()) return;
            Control.requestItemCatalog();
            if (draft.smart && collectItems().size() != builtItemCount) build();
            else paint();
            root.postDelayed(this, 1000);
        }
    };

    private static LinearLayout column(Context ui) {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private static TextView line(LinearLayout parent, String title, View.OnClickListener action) {
        Context ui = parent.getContext();
        TextView row = new TextView(ui);
        row.setText(title);
        row.setTextSize(14);
        row.setTextColor(action == null ? AutomationDesign.textPrimary() : AutomationDesign.teal());
        int pad = Theme.dp(ui, 9);
        row.setPadding(0, pad, 0, pad);
        if (action != null) {
            row.setBackground(Theme.rowRipple(ui));
            row.setOnClickListener(action);
        }
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private static void slider(LinearLayout parent, int max, int value, IntConsumer change) {
        SeekBar seek = new SeekBar(parent.getContext());
        seek.setMax(max);
        seek.setProgress(value);
        seek.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar view, int n, boolean user) {
                if (user) change.accept(n);
            }
            public void onStartTrackingTouch(SeekBar view) {}
            public void onStopTrackingTouch(SeekBar view) {}
        });
        parent.addView(seek);
    }

    private static String percent(int n) {
        return n / 10 + (n % 10 == 0 ? "" : "." + n % 10) + "%";
    }

    private void build() {
        root.removeAllViews();
        items.clear();
        itemLabels.clear();
        bar = new ProgressBar(ui, null, android.R.attr.progressBarStyleHorizontal);
        root.addView(bar);
        summary = line(root, "", null);
        CheckBox master = new CheckBox(ui);
        master.setText("Enable automatic item transfer");
        master.setChecked(draft.enabled);
        master.setOnCheckedChangeListener((v, on) -> draft.enabled = on);
        root.addView(master);
        line(root, "Transfer rules", null);
        RadioGroup modes = new RadioGroup(ui);
        modes.setOrientation(LinearLayout.VERTICAL);
        RadioButton fixed = new RadioButton(ui);
        fixed.setText("Use saved item transfer rules");
        fixed.setId(View.generateViewId());
        RadioButton smart = new RadioButton(ui);
        smart.setText("Smart Item Transfer");
        smart.setId(View.generateViewId());
        modes.addView(fixed);
        modes.addView(smart);
        modes.check(draft.smart ? smart.getId() : fixed.getId());
        modes.setOnCheckedChangeListener((group, checkedId) -> {
            boolean nextSmart = checkedId == smart.getId();
            if (draft.smart != nextSmart) {
                draft.smart = nextSmart;
                build();
            }
        });
        root.addView(modes);
        if (!draft.smart) {
            line(root, "The saved item limits are used while automatic item transfer is enabled.", null);
            paint();
            return;
        }
        target = line(root, "", null);
        slider(root, 20, draft.target - 80, n -> {
            draft.target = n + 80;
            paint();
        });
        minimum = line(root, "", v -> number(activity, ui, "Minimum free slots", draft.minimum, false, 9999, n -> {
            draft.minimum = n;
            if (draft.maxFree < n) draft.maxFree = n;
            paint();
        }));
        maximum = line(root, "", v -> number(activity, ui, "Maximum free slots", draft.maxFree, false, 9999, n -> {
            draft.maxFree = Math.max(draft.minimum, n);
            paint();
        }));
        preset = line(root, "", v -> choose("Priority preset", SmartItems.Preset.labels(), n -> {
            draft.setPreset(SmartItems.Preset.values()[n]);
            paint();
        }));
        List<SmartItems.ItemDef> allItems = collectItems();
        builtItemCount = allItems.size();
        for (int group = 0; group < groups.length; group++) {
            final int g = group;
            List<SmartItems.ItemDef> groupItems = new ArrayList<>();
            for (SmartItems.ItemDef def : allItems) if (def.group == g) groupItems.add(def);
            if (g == SmartItems.GROUP_OTHER && groupItems.isEmpty()) {
                groups[g] = null;
                continue;
            }
            LinearLayout section = column(ui);
            groups[g] = line(root, "", v -> {
                expanded[g] = !expanded[g];
                section.setVisibility(expanded[g] ? View.VISIBLE : View.GONE);
                paint();
            });
            root.addView(section);
            section.setVisibility(expanded[g] ? View.VISIBLE : View.GONE);
            for (SmartItems.ItemDef def : groupItems) {
                items.add(def);
                TextView row = line(section, "", v -> edit(def));
                itemLabels.add(row);
            }
        }
        line(root, "Boost reserves · % of total bag", null);
        for (AutomationManagerPreferences.BoostItem item : AutomationManagerPreferences.BoostItem.values()) {
            if (!item.hasReserve) continue;
            int i = item.ordinal();
            line(root, item.label + "   " + percent(draft.boostPercent[i]) + " · minimum "
                    + draft.boostMinimum[i] + "  ›",
                v -> number(activity, ui, item.label + " reserve (%)", draft.boostPercent[i], true, 1000, n -> {
                    number(activity, ui, item.label + " minimum reserve", draft.boostMinimum[i], false, 100000, minVal -> {
                        draft.boostPercent[i] = n;
                        draft.boostMinimum[i] = minVal;
                        build();
                    });
                }));
        }
        line(root, "Rare Candy, boosts, lures & unknown items default to Keep all. Select Smart in each boost’s reserve settings to use surplus.", null);
        paint();
    }

    private void paint() {
        int max = Control.itemBagMax();
        int used = Control.itemBagOccupiedCount();
        bar.setVisibility(max > 0 ? View.VISIBLE : View.GONE);
        bar.setMax(Math.max(1, max));
        bar.setProgress(Math.max(0, used));
        String bag = max > 0 ? used + " / " + max : "Waiting for bag capacity";
        Button save = dialog.getButton(-1);
        save.setEnabled(original == Control.inventory);
        if (!draft.smart) {
            summary.setText(bag);
            return;
        }
        SmartItems.Plan plan = Control.inventoryPlan(draft);
        SmartItems.Preset activePreset = draft.preset != null ? draft.preset : SmartItems.Preset.BALANCED;
        target.setText("Target occupancy   " + draft.target + "%");
        minimum.setText("Minimum free slots   " + draft.minimum + "  ›");
        maximum.setText("Maximum free slots   " + draft.maxFree + "  ›");
        preset.setText("Preset   " + activePreset.label + "  ▾");

        String detail;
        if (plan == null) {
            detail = "Waiting for fresh bag and item data";
        } else if (plan.paused) {
            detail = "Paused · " + plan.pauseReason;
        } else if (plan.fixedOnlyMode) {
            detail = "Fixed-only · " + plan.protectedCount + " protected · " + plan.fixedReserved
                + " fixed · " + plan.freeSlots + " reserved\n" + plan.discardEstimate + " above fixed limits";
        } else {
            detail = plan.protectedCount + " protected · " + plan.budget + " budget · "
                + plan.freeSlots + " reserved"
                + (plan.fixedReserved > 0 ? " · " + plan.fixedReserved + " fixed" : "")
                + "\n" + (plan.discardEstimate > 0 ? plan.discardEstimate + " to trim" : "0 to trim");
        }
        summary.setText(bag + "   ·   " + activePreset.label + "\n" + detail);

        int[] groupCounts = new int[SmartItems.GROUP_NAMES.length];
        int[] groupTrims = new int[SmartItems.GROUP_NAMES.length];
        for (int idx = 0; idx < items.size(); idx++) {
            SmartItems.ItemDef def = items.get(idx);
            int ruleVal = draft.ruleFor(def.id);
            boolean trimming = plan != null && !plan.paused && plan.emittedCaps.containsKey(def.id);
            Integer previewCap = (plan != null && !plan.paused) ? plan.keepCaps.get(def.id) : null;
            String rule;
            if (ruleVal == SmartItems.RULE_KEEP_ALL) {
                rule = "Keep all";
            } else if (SmartItems.isFixedRule(ruleVal)) {
                int fixedCap = SmartItems.decodeFixedCount(ruleVal);
                rule = trimming ? "Fixed · " + fixedCap + " (trim)" : "Fixed · " + fixedCap;
            } else if (trimming) {
                rule = "Auto · trim → " + plan.emittedCaps.get(def.id);
            } else if (previewCap != null) {
                rule = "Auto · keep " + previewCap;
            } else {
                rule = "Auto";
            }
            groupCounts[def.group]++;
            if (trimming) groupTrims[def.group]++;
            int count = Control.berryCount(def.id);
            String qty = count > 0 ? " ×" + count : "";
            TextView row = itemLabels.get(idx);
            row.setText(def.name + qty + "   " + rule + "  ›");
            row.setTextColor(trimming ? AutomationDesign.amber() : AutomationDesign.teal());
        }
        for (int g = 0; g < groups.length; g++) {
            if (groups[g] == null) continue;
            String right = groupTrims[g] > 0
                ? groupTrims[g] + " trimming"
                : groupCounts[g] + " items";
            groups[g].setText((expanded[g] ? "▾  " : "▸  ") + SmartItems.GROUP_NAMES[g] + "   " + right);
        }
    }

    private void edit(SmartItems.ItemDef def) {
        if (!SmartItems.canAutoManage(def.id)) {
            choose(def.name, new String[]{"Fixed count", "Keep all"}, mode -> {
                if (mode == 1) {
                    draft.setRule(def.id, SmartItems.RULE_KEEP_ALL);
                    paint();
                    return;
                }
                int value = draft.ruleFor(def.id);
                int initial = SmartItems.isFixedRule(value) ? SmartItems.decodeFixedCount(value) : Control.berryCount(def.id);
                number(activity, ui, "Keep count", initial, false, SmartItems.MAX_FIXED_COUNT, n -> {
                    draft.setRule(def.id, SmartItems.encodeFixedCount(n));
                    paint();
                });
            });
            return;
        }
        choose(def.name, new String[]{"Auto (priority overflow)", "Fixed count", "Keep all"}, mode -> {
            if (mode == 0) {
                draft.setRule(def.id, SmartItems.RULE_AUTO);
                paint();
                return;
            }
            if (mode == 2) {
                draft.setRule(def.id, SmartItems.RULE_KEEP_ALL);
                paint();
                return;
            }
            int value = draft.ruleFor(def.id);
            int initial = SmartItems.isFixedRule(value) ? SmartItems.decodeFixedCount(value) : Control.berryCount(def.id);
            number(activity, ui, "Keep count", initial, false, SmartItems.MAX_FIXED_COUNT, n -> {
                draft.setRule(def.id, SmartItems.encodeFixedCount(n));
                paint();
            });
        });
    }

    private static void number(Activity activity, Context ui, String title, int value,
            boolean decimal, int max, IntConsumer change) {
        EditText input = new EditText(ui);
        input.setInputType(InputType.TYPE_CLASS_NUMBER | (decimal ? InputType.TYPE_NUMBER_FLAG_DECIMAL : 0));
        input.setText(decimal ? String.valueOf(value / 10.0) : String.valueOf(value));
        input.selectAll();
        AlertDialog box = new AlertDialog.Builder(ui).setTitle(title).setView(input)
            .setNegativeButton("Cancel", null).setPositiveButton("Apply", null).create();
        showBox(activity, box);
        box.getButton(-1).setOnClickListener(v -> {
            try {
                String text = input.getText().toString().replace(',', '.');
                int n = new java.math.BigDecimal(text).movePointRight(decimal ? 1 : 0).intValueExact();
                if (n >= 0 && n <= max) {
                    change.accept(n);
                    box.dismiss();
                    return;
                }
            } catch (ArithmeticException | NumberFormatException invalid) {
                // Keep the editor open for correction.
            }
            input.setError(decimal ? "Enter 0–100 with up to one decimal" : "Enter 0–" + max);
        });
    }

    private static void showBox(Activity activity, AlertDialog box) {
        DialogLifecycle.bind(activity, box, () -> {});
        box.show();
        Theme.chrome(box);
    }

    private void choose(String title, String[] labels, IntConsumer choice) {
        showBox(activity, new AlertDialog.Builder(ui).setTitle(title)
            .setItems(labels, (d, i) -> choice.accept(i)).setNegativeButton("Cancel", null).create());
    }

    static void reserve(Activity activity, Context ui, AutomationManagerPreferences.BoostItem item,
            Runnable refresh, Runnable fixed) {
        int index = item.ordinal();
        SmartItems data = Control.inventory;
        String[] choices = {"Fixed quantity", "Smart Transfer · " + percent(data.boostPercent[index])
            + " · minimum " + data.boostMinimum[index]};
        showBox(activity, new AlertDialog.Builder(ui).setTitle(item.label + " · Reserve in bag")
            .setItems(choices, (d, i) -> {
                if (i == 0) fixed.run();
                else if (data == Control.inventory) {
                    SmartItems next = data.copy();
                    number(activity, ui, item.label + " reserve (%)", next.boostPercent[index], true, 1000, share -> {
                        next.boostPercent[index] = share;
                        number(activity, ui, item.label + " minimum reserve", next.boostMinimum[index], false, 100000, minVal -> {
                            if (data != Control.inventory) return;
                            next.boostMinimum[index] = minVal;
                            next.linked[index] = true;
                            Control.inventory = next;
                            Control.saveSettings();
                            if (refresh != null) refresh.run();
                        });
                    });
                }
            }).setNegativeButton("Cancel", null).create());
    }
}
