package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.Editable;
import android.text.InputType;
import android.text.TextUtils;
import android.text.TextWatcher;
import android.view.Gravity;
import android.view.View;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

/**
 * Shared Auto-transfer inventory items dialog used by both Settings and Automation Manager.
 *
 * <p>Displays a live Item Box Summary card at the top showing:
 * <ul>
 *   <li>Actual occupied space vs. total bag space ({@code total / max}).</li>
 *   <li>Total space reserved/occupied by the user's checked auto-transfer keep caps (live on every
 *       keystroke &amp; toggle), plus a clear warning when rule caps exceed total bag space.</li>
 *   <li>Total count of unchecked items currently sitting in the bag.</li>
 * </ul>
 */
final class ItemTransferDialog {
    private ItemTransferDialog() {}

    static AlertDialog show(final Activity activity, final Runnable onSaved) {
        return show(activity, onSaved, null);
    }

    static AlertDialog show(final Activity activity, final Runnable onSaved, final Runnable onClosed) {
        if (activity == null || activity.isFinishing() || activity.isDestroyed()) return null;
        final Context ui = Theme.wrap(activity);
        Control.requestItemCatalog();

        final LinearLayout form = new LinearLayout(ui);
        form.setOrientation(LinearLayout.VERTICAL);
        form.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 8), Theme.dp(ui, 12), Theme.dp(ui, 8));

        // --- Live Item Box & Planned Rule Space Summary Card ---
        final LinearLayout hero = new LinearLayout(ui);
        hero.setOrientation(LinearLayout.VERTICAL);
        hero.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 10), Theme.dp(ui, 12), Theme.dp(ui, 10));
        hero.setBackground(AutomationDesign.tier2Background(ui));
        LinearLayout.LayoutParams hlp = new LinearLayout.LayoutParams(-1, -2);
        hlp.bottomMargin = Theme.dp(ui, 10);
        form.addView(hero, hlp);

        LinearLayout topRow = new LinearLayout(ui);
        topRow.setOrientation(LinearLayout.HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView heroEyebrow = AutomationDesign.eyebrow(ui, "Item box");
        topRow.addView(heroEyebrow, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView bagValue = new TextView(ui);
        bagValue.setTextSize(13f);
        bagValue.setTypeface(Theme.medium());
        bagValue.setTextColor(AutomationDesign.textPrimary());
        topRow.addView(bagValue);
        hero.addView(topRow);

        // Actual bag usage bar
        final View barTrack = new View(ui);
        final View barFill = new View(ui);
        final android.widget.FrameLayout barFrame = new android.widget.FrameLayout(ui);
        LinearLayout.LayoutParams bflp = new LinearLayout.LayoutParams(-1, Theme.dp(ui, 6));
        bflp.topMargin = Theme.dp(ui, 6);
        bflp.bottomMargin = Theme.dp(ui, 8);
        barTrack.setBackground(AutomationDesign.card(ui, AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke(), 999f));
        barFrame.addView(barTrack, new android.widget.FrameLayout.LayoutParams(-1, -1));
        barFill.setBackground(AutomationDesign.card(ui, AutomationDesign.teal(), 0, 999f));
        barFrame.addView(barFill, new android.widget.FrameLayout.LayoutParams(0, -1));
        hero.addView(barFrame, bflp);

        LinearLayout rulesRow = new LinearLayout(ui);
        rulesRow.setOrientation(LinearLayout.HORIZONTAL);
        rulesRow.setGravity(Gravity.CENTER_VERTICAL);
        TextView rulesLabel = new TextView(ui);
        rulesLabel.setText("Occupied by rules");
        rulesLabel.setTextSize(12f);
        rulesLabel.setTextColor(AutomationDesign.textMuted());
        rulesRow.addView(rulesLabel, new LinearLayout.LayoutParams(0, -2, 1f));
        final TextView rulesValue = new TextView(ui);
        rulesValue.setTextSize(12.5f);
        rulesValue.setTypeface(Theme.medium());
        rulesValue.setTextColor(AutomationDesign.teal());
        rulesRow.addView(rulesValue);
        hero.addView(rulesRow);

        final TextView rulesSub = new TextView(ui);
        rulesSub.setTextSize(11f);
        rulesSub.setTextColor(AutomationDesign.textMuted());
        rulesSub.setPadding(0, Theme.dp(ui, 2), 0, 0);
        hero.addView(rulesSub);

        // --- Enable switch + explanation ---
        final CheckBox enabled = new CheckBox(ui);
        enabled.setText("Enable automatic item transfer");
        enabled.setTextSize(13f);
        enabled.setTextColor(AutomationDesign.textPrimary());
        enabled.setChecked(Control.savedItemTransferEnabled());
        form.addView(enabled);

        TextView explanation = new TextView(ui);
        explanation.setText("Check items to trim and set the max to keep. Unchecked items are kept. 0 removes all of that item.");
        explanation.setTextSize(11.5f);
        explanation.setTextColor(AutomationDesign.textMuted());
        explanation.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 2), Theme.dp(ui, 2), Theme.dp(ui, 6));
        form.addView(explanation);

        // --- Saved rules & limits ---
        final Map<Integer, Integer> limits = new HashMap<>();
        final Set<Integer> selected = new HashSet<>();
        for (String row : Control.itemLimits().split(";")) {
            try {
                String[] b = row.split(":");
                limits.put(Integer.parseInt(b[0]), Integer.parseInt(b[1]));
            } catch (RuntimeException ignored) {}
        }
        for (String row : Control.savedItemRules().split(";")) {
            try {
                String[] b = row.split(":");
                int id = Integer.parseInt(b[0]);
                selected.add(id);
                limits.put(id, Integer.parseInt(b[1]));
            } catch (RuntimeException ignored) {}
        }

        final LinearLayout rows = new LinearLayout(ui);
        rows.setOrientation(LinearLayout.VERTICAL);
        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(rows);
        form.addView(scroll, new LinearLayout.LayoutParams(-1, Theme.dp(ui, 330)));

        final Map<Integer, CheckBox> boxes = new LinkedHashMap<>();
        final Map<Integer, EditText> inputs = new LinkedHashMap<>();
        final Map<Integer, Integer> counts = new HashMap<>();

        final Runnable updateSummary = () -> {
            int bagUsed = Control.itemBagOccupiedCount();
            int bagMax = Control.itemBagMax();
            if (bagUsed < 0) {
                bagValue.setText("Waiting for game…");
            } else if (bagMax > 0) {
                bagValue.setText(String.format(Locale.getDefault(), "%,d / %,d", bagUsed, bagMax));
            } else {
                bagValue.setText(String.format(Locale.getDefault(), "%,d in bag", bagUsed));
            }

            // Bar width & color
            int trackW = barFrame.getWidth();
            float frac = (bagUsed >= 0 && bagMax > 0) ? Math.min(1f, Math.max(0f, bagUsed / (float) bagMax)) : 0f;
            int barColor = frac >= 1f ? AutomationDesign.danger()
                : frac >= 0.85f ? AutomationDesign.amber()
                : AutomationDesign.teal();
            GradientDrawable fillBg = AutomationDesign.card(ui, barColor, 0, 999f);
            barFill.setBackground(fillBg);
            android.view.ViewGroup.LayoutParams lp = barFill.getLayoutParams();
            lp.width = trackW > 0 ? Math.round(trackW * frac) : 0;
            barFill.setLayoutParams(lp);
            barFrame.setVisibility(bagMax > 0 ? View.VISIBLE : View.GONE);

            // Live planned space summed across all checked rows
            int planned = 0;
            int checkedCount = 0;
            int uncheckedBag = 0;
            for (Map.Entry<Integer, CheckBox> entry : boxes.entrySet()) {
                int id = entry.getKey();
                boolean isChecked = entry.getValue().isChecked();
                if (isChecked) {
                    checkedCount++;
                    String raw = inputs.get(id).getText().toString().trim();
                    try {
                        int cap = Integer.parseInt(raw);
                        if (cap > 0) planned += cap;
                    } catch (NumberFormatException ignored) {}
                } else {
                    Integer c = counts.get(id);
                    if (c != null && c > 0) uncheckedBag += c;
                }
            }
            if (bagMax > 0) {
                rulesValue.setText(String.format(Locale.getDefault(), "%,d / %,d", planned, bagMax));
                if (planned > bagMax) {
                    rulesValue.setTextColor(AutomationDesign.danger());
                    rulesSub.setText(String.format(Locale.getDefault(),
                        "⚠ Rules exceed bag space by %,d  ·  %d rules  ·  %,d unchecked in bag",
                        planned - bagMax, checkedCount, uncheckedBag));
                    rulesSub.setTextColor(AutomationDesign.danger());
                } else {
                    int free = bagMax - planned;
                    rulesValue.setTextColor(AutomationDesign.teal());
                    rulesSub.setText(String.format(Locale.getDefault(),
                        "%d rules  ·  %,d left after caps  ·  %,d unchecked in bag",
                        checkedCount, free, uncheckedBag));
                    rulesSub.setTextColor(AutomationDesign.textMuted());
                }
            } else {
                rulesValue.setText(String.format(Locale.getDefault(), "%,d", planned));
                rulesValue.setTextColor(AutomationDesign.teal());
                rulesSub.setText(String.format(Locale.getDefault(),
                    "%d rules selected  ·  %,d unchecked in bag (bag max loads in-game)",
                    checkedCount, uncheckedBag));
                rulesSub.setTextColor(AutomationDesign.textMuted());
            }
        };

        final Runnable dependencies = () -> {
            for (Map.Entry<Integer, CheckBox> entry : boxes.entrySet()) {
                SettingsUi.enabled(entry.getValue(), enabled.isChecked());
                SettingsUi.enabled(inputs.get(entry.getKey()), enabled.isChecked() && entry.getValue().isChecked());
            }
            updateSummary.run();
        };

        final Runnable populate = () -> {
            for (String row : Control.itemCatalog().split("\n")) {
                String[] b = row.split("\\|", -1);
                if (b.length != 3) continue;
                int id, count;
                try {
                    id = Integer.parseInt(b[0]);
                    count = Integer.parseInt(b[2]);
                } catch (NumberFormatException invalid) {
                    continue;
                }
                counts.put(id, count);
                if (boxes.containsKey(id)) {
                    boxes.get(id).setText(b[1] + " (" + count + " in bag)");
                    continue;
                }
                LinearLayout line = new LinearLayout(ui);
                line.setOrientation(LinearLayout.HORIZONTAL);
                line.setGravity(Gravity.CENTER_VERTICAL);
                line.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 3), Theme.dp(ui, 2), Theme.dp(ui, 3));

                final CheckBox box = new CheckBox(ui);
                box.setText(b[1] + " (" + count + " in bag)");
                box.setTextSize(12.5f);
                box.setTextColor(AutomationDesign.textPrimary());
                box.setChecked(selected.contains(id));
                box.setSingleLine(true);
                box.setEllipsize(TextUtils.TruncateAt.END);
                line.addView(box, new LinearLayout.LayoutParams(0, -2, 1f));

                final EditText cap = new EditText(ui);
                cap.setInputType(InputType.TYPE_CLASS_NUMBER);
                cap.setSingleLine(true);
                cap.setHint("Max");
                cap.setTextSize(12.5f);
                cap.setText(String.valueOf(limits.containsKey(id) ? limits.get(id) : 100));
                cap.setContentDescription("Maximum " + b[1] + " to keep");
                Theme.styleField(cap);
                SettingsUi.enabled(cap, enabled.isChecked() && box.isChecked());

                box.setOnCheckedChangeListener((button, checked) -> {
                    SettingsUi.enabled(cap, enabled.isChecked() && checked);
                    updateSummary.run();
                });
                cap.addTextChangedListener(new TextWatcher() {
                    public void beforeTextChanged(CharSequence s, int st, int c, int a) {}
                    public void onTextChanged(CharSequence s, int st, int b, int c) { updateSummary.run(); }
                    public void afterTextChanged(Editable s) {}
                });

                line.addView(cap, new LinearLayout.LayoutParams(Theme.dp(ui, 78), -2));
                rows.addView(line);
                boxes.put(id, box);
                inputs.put(id, cap);
            }
            updateSummary.run();
        };

        populate.run();
        enabled.setOnCheckedChangeListener((v, on) -> dependencies.run());
        dependencies.run();
        barFrame.addOnLayoutChangeListener((v, l, t, r, b, ol, ot, or, ob) -> updateSummary.run());

        final TextView status = new TextView(ui);
        status.setText(Control.itemStatus());
        status.setTextSize(11f);
        status.setTextColor(AutomationDesign.textMuted());
        status.setPadding(Theme.dp(ui, 2), Theme.dp(ui, 6), Theme.dp(ui, 2), 0);
        form.addView(status);

        final AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Auto-transfer items")
            .setView(form)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save & apply", null)
            .create();
        final Handler handler = new Handler(Looper.getMainLooper());
        final Runnable[] poll = new Runnable[1];
        poll[0] = () -> {
            if (!dialog.isShowing()) return;
            Control.requestItemCatalog();
            populate.run();
            dependencies.run();
            status.setText(Control.itemStatus());
            handler.postDelayed(poll[0], 1000);
        };
        DialogLifecycle.bind(activity, dialog, () -> {
            handler.removeCallbacks(poll[0]);
            if (onClosed != null) onClosed.run();
        });
        dialog.setOnShowListener(d -> {
            Theme.style(form);
            Theme.chrome(dialog);
            hero.setBackground(AutomationDesign.tier2Background(ui));
            heroEyebrow.setTextColor(AutomationDesign.textEyebrow());
            bagValue.setTextColor(AutomationDesign.textPrimary());
            rulesLabel.setTextColor(AutomationDesign.textMuted());
            explanation.setTextColor(AutomationDesign.textMuted());
            status.setTextColor(AutomationDesign.textMuted());
            updateSummary.run();
            handler.post(poll[0]);
        });
        dialog.show();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            StringBuilder rules = new StringBuilder();
            StringBuilder all = new StringBuilder();
            for (Map.Entry<Integer, EditText> e : inputs.entrySet()) {
                int cap;
                try {
                    cap = Integer.parseInt(e.getValue().getText().toString().trim());
                    if (cap < 0 || cap > 100000) throw new NumberFormatException();
                } catch (NumberFormatException invalid) {
                    e.getValue().setError("Enter 0 to 100000");
                    return;
                }
                String rule = e.getKey() + ":" + cap + ";";
                all.append(rule);
                if (boxes.get(e.getKey()).isChecked()) rules.append(rule);
            }
            Control.saveItemRules(enabled.isChecked(), rules.toString(), all.toString());
            dialog.dismiss();
            if (onSaved != null) onSaved.run();
        });
        return dialog;
    }
}
