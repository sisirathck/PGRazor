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
import java.util.Arrays;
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
    private boolean nonRecyclableExpanded;
    private final List<SmartItems.ItemDef> items = new ArrayList<>();
    private final List<TextView> itemLabels = new ArrayList<>();
    private TextView summary, target, minimum, preset, nonRecyclableHeader;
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
        int pad = Theme.dp(ui, 16);
        root.setPadding(pad, 0, pad, pad);
        scroll.addView(root);
        dialog = new AlertDialog.Builder(ui).setTitle("Item transfer rules").setView(scroll)
            .setNegativeButton("Cancel", null).setNeutralButton("Reset", null)
            .setPositiveButton("Save & apply", null).create();
        DialogLifecycle.bind(activity, dialog, () -> root.removeCallbacks(poll));
        dialog.show();
        Theme.chrome(dialog);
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
                        merged.put(id, new SmartItems.ItemDef(id, name.isEmpty() ? "Item " + id : name, SmartItems.GROUP_OTHER));
                } catch (NumberFormatException ignored) {}
            }
        }
        for (Integer id : draft.extra.keySet()) {
            if (id > 0 && !merged.containsKey(id))
                merged.put(id, new SmartItems.ItemDef(id, "Item " + id, SmartItems.GROUP_OTHER));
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
            line(root, "The saved item limits are used while Automation Manager runs.", null);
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
            paint();
        }));
        preset = line(root, "", v -> choose("Preset", SmartItems.PRESETS, n -> {
            draft.shares = SmartItems.SHARES[n].clone();
            build();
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
                int rule = draft.ruleFor(def.id);
                if (rule >= 0 && rule != SmartItems.KEEP) {
                    slider(section, 1000, rule, n -> {
                        draft.setRule(def.id, n);
                        paint();
                    });
                }
            }
        }
        LinearLayout protectedSection = column(ui);
        nonRecyclableHeader = line(root, (nonRecyclableExpanded ? "▾  " : "▸  ") + "Non-recyclable (protected)", v -> {
            nonRecyclableExpanded = !nonRecyclableExpanded;
            protectedSection.setVisibility(nonRecyclableExpanded ? View.VISIBLE : View.GONE);
            nonRecyclableHeader.setText((nonRecyclableExpanded ? "▾  " : "▸  ") + "Non-recyclable (protected)");
        });
        root.addView(protectedSection);
        protectedSection.setVisibility(nonRecyclableExpanded ? View.VISIBLE : View.GONE);
        for (String protectedName : SmartItems.NON_RECYCLABLE)
            line(protectedSection, protectedName + "   Always kept", null);
        line(protectedSection, "Items without a trash icon in Pokémon GO cannot be discarded.", null);
        line(root, "Boost reserves · % of total bag", null);
        for (AutomationManagerPreferences.BoostItem item : AutomationManagerPreferences.BoostItem.values()) {
            if (!item.hasReserve) continue;
            int i = item.ordinal();
            line(root, item.label + "   " + percent(draft.boostPercent[i]) + " · minimum "
                    + draft.boostMinimum[i] + "  ›",
                v -> number(activity, ui, item.label + " reserve (%)", draft.boostPercent[i], true, 1000, n -> {
                    number(activity, ui, item.label + " minimum reserve", draft.boostMinimum[i], false, 100000, minimum -> {
                        draft.boostPercent[i] = n;
                        draft.boostMinimum[i] = minimum;
                        build();
                    });
                }));
        }
        line(root, "New items default to Keep all. Select Smart in each boost’s reserve settings to use surplus.", null);
        paint();
    }

    private void paint() {
        int max = Control.itemBagMax();
        int used = Control.itemBagOccupiedCount();
        bar.setVisibility(max > 0 ? View.VISIBLE : View.GONE);
        bar.setMax(Math.max(1, max));
        bar.setProgress(Math.max(0, used));
        String bag = max > 0 ? used + " / " + max : "Waiting for bag capacity";
        int allocated = draft.allocated();
        Button save = dialog.getButton(-1);
        save.setEnabled(allocated <= 1000 && original == Control.inventory);
        if (!draft.smart) {
            summary.setText(bag);
            return;
        }
        SmartItems.Plan plan = Control.inventoryPlan(draft);
        target.setText("Target occupancy   " + draft.target + "%");
        minimum.setText("Minimum free slots   " + draft.minimum + "  ›");
        String name = "Custom";
        for (int i = 0; i < SmartItems.SHARES.length; i++)
            if (Arrays.equals(draft.shares, SmartItems.SHARES[i]) && draft.extra.isEmpty())
                name = SmartItems.PRESETS[i];
        preset.setText("Preset   " + name + "  ▾");
        String detail = allocated > 1000 ? "Reduce shares to 100% or less"
            : plan == null ? "Paused · needs current bag data and space after protected items and fixed caps"
            : plan.protectedCount + " protected · " + plan.available + " to allocate · "
                + draft.free(max) + " reserved\n" + plan.discard + " above limits";
        summary.setText(bag + "   ·   " + percent(allocated) + " allocated\n" + detail);
        int[] groupSums = new int[SmartItems.GROUP_NAMES.length];
        int[] groupCounts = new int[SmartItems.GROUP_NAMES.length];
        for (int idx = 0; idx < items.size(); idx++) {
            SmartItems.ItemDef def = items.get(idx);
            int n = draft.ruleFor(def.id);
            String rule = "Keep all";
            if (n < 0) rule = "Fixed · " + (-n - 1);
            else if (n != SmartItems.KEEP) {
                groupSums[def.group] += n;
                rule = percent(n) + (plan == null ? "" : " · keep " + plan.capFor(def.id));
            }
            groupCounts[def.group]++;
            int count = Control.berryCount(def.id);
            String qty = count > 0 ? " ×" + count : "";
            itemLabels.get(idx).setText(def.name + qty + "   " + rule + "  ›");
        }
        for (int g = 0; g < groups.length; g++) {
            if (groups[g] == null) continue;
            String right = groupSums[g] > 0 ? percent(groupSums[g]) : groupCounts[g] + " items";
            groups[g].setText((expanded[g] ? "▾  " : "▸  ") + SmartItems.GROUP_NAMES[g] + "   " + right);
        }
    }

    private void edit(SmartItems.ItemDef def) {
        int core = SmartItems.coreIndex(def.id);
        if (core < 0) {
            choose(def.name, new String[]{"Fixed count","Keep all"}, mode -> {
                if (mode == 1) {
                    draft.setRule(def.id, SmartItems.KEEP);
                    build();
                    return;
                }
                int value = draft.ruleFor(def.id);
                int initial = value < 0 ? -value - 1 : Control.berryCount(def.id);
                number(activity, ui, "Keep count", initial, false, 10000, n -> {
                    draft.setRule(def.id, -n - 1);
                    build();
                });
            });
            return;
        }
        choose(def.name, new String[]{"Smart %","Fixed count","Keep all"}, mode -> {
            if (mode == 2) {
                draft.setRule(def.id, SmartItems.KEEP);
                build();
                return;
            }
            int value = draft.ruleFor(def.id);
            boolean share = mode == 0;
            int initial = share ? (value >= 0 && value <= 1000 ? value : SmartItems.SHARES[0][core])
                : (value < 0 ? -value - 1 : Control.berryCount(def.id));
            number(activity, ui, share ? "Share (%)" : "Keep count", initial, share, share ? 1000 : 10000, n -> {
                draft.setRule(def.id, share ? n : -n - 1);
                build();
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
                        number(activity, ui, item.label + " minimum reserve", next.boostMinimum[index], false, 100000, minimum -> {
                            if (data != Control.inventory) return;
                            next.boostMinimum[index] = minimum;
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
