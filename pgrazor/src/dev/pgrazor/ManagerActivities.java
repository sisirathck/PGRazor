package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;
import android.widget.Toast;
import dev.pgrazor.AutomationManagerPlan.Kind;
import dev.pgrazor.AutomationManagerPlan.Step;
import dev.pgrazor.AutomationStepRegistry.AutomationStepAdapter;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Consumer;

/**
 * Repeatable, drag-and-drop ordered activity queue powered by {@link AutomationStepRegistry}.
 */
final class ManagerActivities {
    private final Activity activity;
    private final Context ui;
    private final LinearLayout setSection;
    private final LinearLayout setCards;
    private final TextView setTitle;
    private final TextView addSet;
    private final LinearLayout cards;
    private final DragReorder reorder;
    private final Button footerAdd;
    private final boolean phone;
    private String rendered;
    private Runnable update;

    ManagerActivities(Activity activity, LinearLayout body, boolean phone) {
        this.phone = phone;
        this.activity = activity;
        this.ui = body.getContext();
        installUiBridge();
        int inset = Theme.dp(ui, phone ? 6 : 12);
        body.setPadding(inset, Theme.dp(ui, 2), inset, inset);

        setSection = column();
        int setInset = Theme.dp(ui, phone ? 8 : 12);
        setSection.setPadding(setInset, setInset, setInset, setInset);
        LinearLayout.LayoutParams sectionParams = new LinearLayout.LayoutParams(-1, -2);
        sectionParams.bottomMargin = Theme.dp(ui, 8);
        body.addView(setSection, sectionParams);

        LinearLayout setHeader = new LinearLayout(ui);
        setHeader.setGravity(Gravity.CENTER_VERTICAL);
        setSection.addView(setHeader);
        setTitle = new TextView(ui);
        setTitle.setText(Kind.SET.title);
        setTitle.setTextSize(14f);
        setTitle.setTypeface(Theme.medium());
        setHeader.addView(setTitle, new LinearLayout.LayoutParams(0, -2, 1f));
        addSet = AutomationDesign.tealPill(ui, "+ Add set");
        addSet.setMinHeight(Theme.dp(ui, 40));
        addSet.setGravity(Gravity.CENTER);
        addSet.setContentDescription("Add Activity Set");
        addSet.setOnClickListener(v -> {
            if (!AutomationManager.active() && canAdd(AutomationManager.activities())) {
                editSet(null, step -> saveStep(-1, step));
            }
        });
        setHeader.addView(addSet);
        setCards = activityCards();
        setSection.addView(setCards);

        cards = activityCards();
        body.addView(cards);

        reorder = new DragReorder(cards, this::commitVisualOrder);

        footerAdd = new Button(ui);
        footerAdd.setAllCaps(false);
        footerAdd.setText("+   Add activity");
        footerAdd.setTextSize(12.5f);
        footerAdd.setTypeface(Theme.medium());
        footerAdd.setStateListAnimator(null);
        footerAdd.setElevation(0);
        footerAdd.setOnClickListener(v -> openAddPicker());
        LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-1, Theme.dp(ui, 40));
        alp.topMargin = Theme.dp(ui, 8);
        body.addView(footerAdd, alp);
        styleAddControls();
    }

    private static void installUiBridge() {
        AutomationStepRegistry.setUiBridge((id, rawActivity) -> {
            if (!(rawActivity instanceof Activity)) return;
            Activity act = (Activity) rawActivity;
            if ("ez_dailies".equals(id)) EzDailiesDialog.show(act);
            else if ("auto_walk".equals(id)) AutoWalkDialog.show(act);
        });
    }

    private void styleAddControls() {
        setSection.setBackground(AutomationDesign.tealSoftBackground(ui, 10f));
        setTitle.setTextColor(AutomationDesign.textPrimary());
        addSet.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
        addSet.setTextColor(AutomationDesign.teal());
        footerAdd.setBackground(SettingsUi.ripple(AutomationDesign.tealSoftBackground(ui, 10f)));
        footerAdd.setTextColor(AutomationDesign.teal());
    }

    void applyTheme() {
        styleAddControls();
        rendered = null;
        if (update != null) update.run();
    }

    private void show(AlertDialog dialog) {
        DialogLifecycle.bind(activity, dialog, () -> {});
        dialog.show();
        Theme.chrome(dialog);
    }

    private LinearLayout column() {
        LinearLayout box = new LinearLayout(ui);
        box.setOrientation(LinearLayout.VERTICAL);
        return box;
    }

    private LinearLayout activityCards() {
        LinearLayout list = column();
        list.setShowDividers(LinearLayout.SHOW_DIVIDER_MIDDLE);
        list.setDividerDrawable(SettingsUi.gap(ui, 8));
        return list;
    }

    private void commitVisualOrder() {
        if (AutomationManager.active()) return;
        List<Step> reordered = new ArrayList<>();
        for (int i = 0; i < cards.getChildCount(); i++) {
            Object tag = cards.getChildAt(i).getTag();
            if (tag instanceof Step) reordered.add((Step) tag);
        }
        List<Step> steps = AutomationManager.activities();
        List<Step> ordinary = new ArrayList<>(steps);
        ordinary.removeIf(step -> step.kind == Kind.SET);
        if (reordered.size() != cards.getChildCount() || reordered.size() != ordinary.size()
                || !ordinary.containsAll(reordered)) return;

        // The activity rows can be rearranged without moving any of the set positions.
        int next = 0;
        for (int i = 0; i < steps.size(); i++) {
            if (steps.get(i).kind != Kind.SET) steps.set(i, reordered.get(next++));
        }
        save(steps);
    }

    /** Opens the registry-driven picker with the individual activities shared by both lists. */
    void openAddPicker() {
        if (AutomationManager.active()) {
            Toast.makeText(ui, "Stop the active session before editing activities.", Toast.LENGTH_SHORT).show();
            return;
        }
        openPicker(AutomationManager.activities(), false, step -> saveStep(-1, step));
    }

    private boolean canAdd(List<Step> existing) {
        if (existing.size() < AutomationManagerPlan.LIMIT) return true;
        Toast.makeText(ui, "Maximum of " + AutomationManagerPlan.LIMIT + " activities reached.", Toast.LENGTH_SHORT).show();
        return false;
    }

    private void openPicker(List<Step> existing, boolean inSet, Consumer<Step> onSave) {
        if (!canAdd(existing)) return;
        LinearLayout list = column();
        list.setPadding(Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4), Theme.dp(ui, 4));
        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(list);

        final AlertDialog[] holder = new AlertDialog[1];
        for (AutomationStepAdapter adapter : AutomationStepRegistry.all()) {
            addPickerRow(list, adapter.label(), adapter.subtitle(), () -> {
                holder[0].dismiss();
                Kind kind = Kind.fromId(adapter.id());
                if (kind == Kind.CONSUMABLES) {
                    editConsumables(UUID.randomUUID().toString(), 0, onSave);
                    return;
                }
                Step step;
                if (kind == Kind.DAILIES) {
                    step = new Step(EzDailies.steps() == 0 ? EzDailies.ALL : EzDailies.steps(),
                        150, false, -1, -1, -1);
                } else if (kind == Kind.WALK) {
                    step = new Step(UUID.randomUUID().toString(), kind, 0, 150, 1, -1, -1, -1, -1, -1, -1, 0);
                } else {
                    step = Step.create(kind);
                }
                editStep(step, inSet, onSave);
            });
        }

        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle("Add activity")
            .setView(scroll)
            .setNegativeButton("Close", null)
            .create();
        holder[0] = dialog;
        show(dialog);
    }

    private void addPickerRow(LinearLayout list, String label, String subtitle, Runnable onClick) {
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 10), Theme.dp(ui, 12), Theme.dp(ui, 10));
        row.setMinimumHeight(Theme.dp(ui, 52));
        row.setBackground(SettingsUi.ripple(AutomationDesign.tier2Background(ui)));

        LinearLayout textCol = column();
        TextView title = new TextView(ui);
        title.setText(label);
        title.setTextSize(13.5f);
        title.setTypeface(Theme.medium());
        title.setTextColor(AutomationDesign.textPrimary());
        textCol.addView(title);

        TextView sub = new TextView(ui);
        sub.setText(subtitle);
        sub.setTextSize(11.5f);
        sub.setTextColor(AutomationDesign.textMuted());
        sub.setMaxLines(2);
        sub.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(sub);
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = AutomationDesign.tealPill(ui, "+ Add");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = Theme.dp(ui, 8);
        row.addView(badge, blp);

        row.setOnClickListener(v -> onClick.run());
        LinearLayout.LayoutParams rlp = new LinearLayout.LayoutParams(-1, -2);
        rlp.bottomMargin = Theme.dp(ui, 7);
        list.addView(row, rlp);
    }

    void refresh(Runnable update) {
        this.update = update;
        if (reorder.dragging()) return;
        List<Step> steps = AutomationManager.activities();
        boolean active = AutomationManager.active();
        int current = AutomationManager.currentActivity();
        StringBuilder key = new StringBuilder().append(active).append(current);
        for (Step step : steps) {
            key.append('/').append(step.encode());
            if (step.daily()) {
                key.append(':').append(EzDailies.pending(step.dailyMask));
                if (active) for (EzDailies.Step task : EzDailies.ORDER) key.append(EzDailies.result(task));
            }
        }
        if (key.toString().equals(rendered)) return;
        rendered = key.toString();
        cards.removeAllViews();
        setCards.removeAllViews();
        addSet.setVisibility(active || steps.size() >= AutomationManagerPlan.LIMIT ? View.GONE : View.VISIBLE);
        footerAdd.setVisibility(active || (phone && steps.size() < 3) || steps.size() >= AutomationManagerPlan.LIMIT ? View.GONE : View.VISIBLE);

        if (steps.isEmpty()) {
            setSection.setVisibility(active ? View.GONE : View.VISIBLE);
            LinearLayout emptyCard = column();
            emptyCard.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12), Theme.dp(ui, 12));
            emptyCard.setBackground(AutomationDesign.tier2Background(ui));
            TextView empty = new TextView(ui);
            empty.setText("Catch & spin run using Global Settings. Tap + Add to build an ordered sequence.");
            empty.setTextSize(12f);
            empty.setTextColor(AutomationDesign.textMuted());
            empty.setLineSpacing(Theme.dp(ui, 2), 1.15f);
            emptyCard.addView(empty);
            cards.addView(emptyCard);
            return;
        }

        for (int i = 0; i < steps.size(); i++) {
            final int index = i;
            Step step = steps.get(i);
            boolean set = step.kind == Kind.SET;
            renderActivityRow(set ? setCards : cards, set ? null : reorder,
                step, index, active, active && current == index, active && current > index,
                () -> edit(index, step), () -> duplicateAt(index), () -> confirmDelete(step));
        }
        setSection.setVisibility(!active || setCards.getChildCount() > 0 ? View.VISIBLE : View.GONE);
    }

    private void renderActivityRow(LinearLayout list, DragReorder drag, Step step, int position,
                                   boolean active, boolean isCurrent, boolean isDone,
                                   Runnable configure, Runnable duplicate, Runnable delete) {
        LinearLayout row = new LinearLayout(ui);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        if (phone) row.setPadding(0, Theme.dp(ui, 4), 0, Theme.dp(ui, 4));
        else row.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 9), Theme.dp(ui, 8), Theme.dp(ui, 9));
        row.setMinimumHeight(Theme.dp(ui, 56));
        row.setBackground(isCurrent
            ? AutomationDesign.tier2ActiveBackground(ui)
            : SettingsUi.ripple(AutomationDesign.tier2Background(ui)));
        row.setTag(step);
        list.addView(row, new LinearLayout.LayoutParams(-1, -2));

        if (!active && drag != null) {
            AutomationDesign.GripDots grip = new AutomationDesign.GripDots(ui, step.title());
            row.addView(grip, new LinearLayout.LayoutParams(Theme.dp(ui, phone ? 32 : 22), Theme.dp(ui, phone ? 48 : 38)));
            drag.grip(row, grip);
        }

        // Priority number badge (1, 2, 3...)
        TextView badge = new TextView(ui);
        badge.setText(isDone ? "✓" : String.valueOf(position + 1));
        badge.setTextSize(11.5f);
        badge.setTypeface(Theme.medium());
        badge.setGravity(Gravity.CENTER);
        badge.setTextColor(isCurrent ? AutomationDesign.teal()
            : isDone ? AutomationDesign.success() : AutomationDesign.textMuted());
        badge.setBackground(AutomationDesign.card(ui,
            isCurrent ? AutomationDesign.tealSoft() : isDone ? AutomationDesign.successSoft() : AutomationDesign.tier1Card(),
            isCurrent ? AutomationDesign.teal() : isDone ? AutomationDesign.successStroke() : AutomationDesign.tier2Stroke(),
            7f));
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(Theme.dp(ui, 24), Theme.dp(ui, 24));
        blp.leftMargin = Theme.dp(ui, active || drag == null ? 4 : 2);
        blp.rightMargin = Theme.dp(ui, 9);
        row.addView(badge, blp);

        // Title + crisp 1-line summary (+ inline daily status pill for EZ Button Dailies)
        LinearLayout textCol = column();
        TextView title = new TextView(ui);
        title.setText(step.title());
        title.setTextSize(13.5f);
        title.setTypeface(Theme.medium());
        title.setTextColor(AutomationDesign.textPrimary());
        title.setSingleLine(!phone);
        if (phone) title.setMaxLines(2);
        title.setEllipsize(TextUtils.TruncateAt.END);
        textCol.addView(title);

        if (step.daily()) {
            int pendingBits = EzDailies.pending(step.dailyMask);
            boolean allDoneToday = pendingBits == 0;
            LinearLayout pillRow = new LinearLayout(ui);
            pillRow.setOrientation(LinearLayout.HORIZONTAL);
            pillRow.setGravity(Gravity.CENTER_VERTICAL);
            LinearLayout.LayoutParams prlp = new LinearLayout.LayoutParams(-1, -2);
            prlp.topMargin = Theme.dp(ui, 3);
            textCol.addView(pillRow, prlp);

            TextView statusPill = allDoneToday
                ? AutomationDesign.successPill(ui, "✓ Completed today")
                : AutomationDesign.tealPill(ui, Integer.bitCount(step.dailyMask & ~pendingBits)
                    + "/" + Integer.bitCount(step.dailyMask) + " completed today");
            if (step.timeLimitMinutes > 0)
                statusPill.append(" · " + step.timeLimitMinutes + " min max");
            statusPill.setTextSize(10.5f);
            statusPill.setPadding(Theme.dp(ui, 6), Theme.dp(ui, 1.5f), Theme.dp(ui, 6), Theme.dp(ui, 1.5f));
            pillRow.addView(statusPill);
        } else {
            StringBuilder summary = new StringBuilder(step.summary());
            if (isCurrent) summary.append(" · Active");
            else if (isDone) summary.append(" · Done");
            TextView sub = new TextView(ui);
            sub.setText(summary.toString());
            sub.setTextSize(11.5f);
            sub.setTextColor(isCurrent ? AutomationDesign.teal() : AutomationDesign.textMuted());
            sub.setMaxLines(step.kind == Kind.CONSUMABLES ? 3 : 1);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            textCol.addView(sub);
        }
        row.addView(textCol, new LinearLayout.LayoutParams(0, -2, 1f));

        if (!active && (phone || step.kind == Kind.SET)) {
            TextView more = new TextView(ui);
            more.setText("⋮");
            more.setTextSize(20f);
            more.setTextColor(AutomationDesign.teal());
            more.setGravity(Gravity.CENTER);
            more.setContentDescription("Options for " + step.title());
            more.setOnClickListener(anchor -> {
                PopupMenu menu = new PopupMenu(ui, anchor);
                menu.getMenu().add("Configure").setOnMenuItemClickListener(item -> {
                    configure.run();
                    return true;
                });
                menu.getMenu().add("Duplicate").setOnMenuItemClickListener(item -> {
                    duplicate.run();
                    return true;
                });
                menu.getMenu().add("Delete").setOnMenuItemClickListener(item -> {
                    delete.run();
                    return true;
                });
                if (step.kind == Kind.SET) addPositionActions(menu, step);
                menu.show();
            });
            row.addView(more, Theme.dp(ui, 44), Theme.dp(ui, 48));
        } else if (!active) {
            addRowAction(row, "⚙", "Configure " + step.title(), AutomationDesign.teal(),
                configure);
            addRowAction(row, "⧉", "Duplicate " + step.title(), AutomationDesign.teal(),
                duplicate);
            addRowAction(row, "×", "Delete " + step.title(), AutomationDesign.danger(),
                delete);
        }

        row.setClickable(true);
        row.setFocusable(true);
        row.setOnClickListener(v -> {
            if (active) {
                Toast.makeText(ui, "Stop the session to edit steps.", Toast.LENGTH_SHORT).show();
            } else {
                configure.run();
            }
        });
    }

    private void addPositionActions(PopupMenu menu, Step step) {
        List<Step> steps = AutomationManager.activities();
        int position = steps.indexOf(step);
        if (position > 0) {
            menu.getMenu().add("Move earlier in plan").setOnMenuItemClickListener(item -> {
                moveSet(step, -1);
                return true;
            });
        }
        if (position >= 0 && position < steps.size() - 1) {
            menu.getMenu().add("Move later in plan").setOnMenuItemClickListener(item -> {
                moveSet(step, 1);
                return true;
            });
        }
    }

    private void moveSet(Step step, int offset) {
        if (AutomationManager.active()) return;
        List<Step> steps = AutomationManager.activities();
        int position = steps.indexOf(step);
        int destination = position + offset;
        if (position < 0 || destination < 0 || destination >= steps.size()) return;
        steps.remove(position);
        steps.add(destination, step);
        save(steps);
    }

    private void addRowAction(LinearLayout row, String icon, String label, int color, Runnable action) {
        TextView button = AutomationDesign.tealPill(ui, icon);
        button.setGravity(Gravity.CENTER);
        button.setTextSize(16f);
        button.setTextColor(color);
        button.setPadding(0, 0, 0, 0);
        button.setContentDescription(label);
        button.setFocusable(true);
        button.setOnClickListener(v -> action.run());
        LinearLayout.LayoutParams size = new LinearLayout.LayoutParams(Theme.dp(ui, 40), Theme.dp(ui, 44));
        size.leftMargin = Theme.dp(ui, 3);
        row.addView(button, size);
    }

    private void confirmDelete(Step step) {
        if (AutomationManager.active()) return;
        show(new AlertDialog.Builder(ui)
            .setTitle("Delete " + step.title() + "?")
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Delete", (d, which) -> {
                if (AutomationManager.active()) return;
                List<Step> steps = AutomationManager.activities();
                if (steps.removeIf(item -> item.id.equals(step.id))) save(steps);
            }).create());
    }

    private void duplicateAt(int index) {
        if (AutomationManager.active()) return;
        List<Step> steps = AutomationManager.activities();
        if (index < 0 || index >= steps.size()) return;
        if (!canAdd(steps)) return;
        Step source = steps.get(index);
        Step copy = source.duplicate(true);
        steps.add(copy);
        save(steps);
        Toast.makeText(ui, "Duplicated " + source.title(), Toast.LENGTH_SHORT).show();
    }

    private void save(List<Step> steps) {
        rendered = null;
        AutomationManager.replaceActivities(steps);
        if (update != null) update.run();
    }

    private void editConsumables(String id, int selected, Consumer<Step> onSave) {
        LinearLayout box = column();
        int pad = Theme.dp(ui, 16);
        box.setPadding(pad, 0, pad, pad);
        List<CheckBox> items = new ArrayList<>();
        for (int i = 0; i < AodBoosts.NAMES.length; i++) {
            CheckBox item = new CheckBox(ui);
            item.setChecked((selected & (1 << i)) != 0);
            items.add(item);
            box.addView(item);
        }
        TextView hint = new TextView(ui);
        hint.setText("Scheduled items ignore reserves. Only one incense can be active at a time.");
        hint.setTextColor(AutomationDesign.textMuted());
        box.addView(hint);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(Kind.CONSUMABLES.title).setView(box)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        show(dialog);
        new Runnable() {
            @Override public void run() {
                if (!dialog.isShowing()) return;
                Control.requestBoostInventory();
                long now = android.os.SystemClock.elapsedRealtime();
                for (int i = 0; i < items.size(); i++)
                    items.get(i).setText(AodBoosts.NAMES[i] + " · " + Control.activityBoosts.stockLabel(i, now));
                box.postDelayed(this, 1000);
            }
        }.run();
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (AutomationManager.active()) return;
            int mask = 0;
            for (int i = 0; i < items.size(); i++) if (items.get(i).isChecked()) mask |= 1 << i;
            if (mask == 0) {
                Toast.makeText(ui, "Select at least one consumable.", Toast.LENGTH_SHORT).show();
                return;
            }
            onSave.accept(Step.consumables(id, mask));
            dialog.dismiss();
        });
    }

    private void editSet(Step set, Consumer<Step> onSave) {
        String id = set == null ? UUID.randomUUID().toString() : set.id;
        List<Step> draft = set == null ? new ArrayList<>() : new ArrayList<>(set.children);
        LinearLayout box = column();
        int pad = Theme.dp(ui, 16);
        box.setPadding(pad, 0, pad, pad);
        TextView label = new TextView(ui);
        label.setText(Kind.SET.quantity);
        box.addView(label);
        EditText count = new EditText(ui);
        count.setId(View.generateViewId());
        label.setLabelFor(count.getId());
        count.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        count.setText(Integer.toString(set == null ? Kind.SET.defaultCount : set.count));
        box.addView(count);
        sectionLabel(box, "Activities");
        LinearLayout children = activityCards();
        box.addView(children);
        Button add = new Button(ui);
        add.setAllCaps(false);
        add.setText("+ Add activity");
        box.addView(add);
        DragReorder[] childOrderRef = new DragReorder[1];
        DragReorder childOrder = childOrderRef[0] = new DragReorder(children, () -> {
            draft.clear();
            for (int i = 0; i < children.getChildCount(); i++) draft.add((Step) children.getChildAt(i).getTag());
            renderSetChildren(draft, children, childOrderRef[0]);
        });
        Runnable render = () -> renderSetChildren(draft, children, childOrder);
        add.setOnClickListener(v -> openPicker(draft, true, step -> {
            draft.add(step);
            render.run();
        }));
        render.run();
        ScrollView content = new ScrollView(ui);
        content.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(ui).setTitle(Kind.SET.title).setView(content)
            .setNegativeButton("Cancel", null).setPositiveButton("Save", null).create();
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (AutomationManager.active()) return;
            int runs;
            try { runs = Integer.parseInt(count.getText().toString().trim()); }
            catch (NumberFormatException invalid) { runs = 0; }
            if (runs < 1 || runs > Kind.SET.maxCount) {
                count.setError("Enter 1–" + Kind.SET.maxCount);
                return;
            }
            if (draft.isEmpty()) {
                Toast.makeText(ui, "Add at least one activity to the Activity Set.", Toast.LENGTH_SHORT).show();
                return;
            }
            onSave.accept(Step.set(id, runs, draft));
            dialog.dismiss();
        });
    }

    private void renderSetChildren(List<Step> draft, LinearLayout children, DragReorder order) {
        children.removeAllViews();
        for (int i = 0; i < draft.size(); i++) {
            final int index = i;
            Step step = draft.get(i);
            renderActivityRow(children, order, step, index, false, false, false,
                () -> editStep(step, true, changed -> {
                    draft.set(index, changed);
                    renderSetChildren(draft, children, order);
                }),
                () -> {
                    if (!canAdd(draft)) return;
                    draft.add(step.duplicate(true));
                    renderSetChildren(draft, children, order);
                },
                () -> show(new AlertDialog.Builder(ui)
                    .setTitle("Delete " + step.title() + "?")
                    .setNegativeButton("Cancel", null)
                    .setPositiveButton("Delete", (d, which) -> {
                        draft.remove(index);
                        renderSetChildren(draft, children, order);
                    }).create()));
        }
    }

    private SeekBar slider(LinearLayout box, String name, int value, int min, int max, String unit) {
        LinearLayout head = new LinearLayout(ui);
        head.setOrientation(LinearLayout.HORIZONTAL);
        head.setGravity(Gravity.CENTER_VERTICAL);
        head.setPadding(0, Theme.dp(ui, 8), 0, Theme.dp(ui, 2));
        TextView title = new TextView(ui);
        title.setText(name);
        title.setTextSize(12.5f);
        title.setTypeface(Theme.medium());
        title.setTextColor(AutomationDesign.textPrimary());
        head.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView val = new TextView(ui);
        val.setTextSize(12f);
        val.setTypeface(Theme.medium());
        val.setTextColor(AutomationDesign.teal());
        head.addView(val);
        box.addView(head);

        SeekBar bar = new SeekBar(ui);
        bar.setMax(max - min);
        bar.setContentDescription(name);
        AutomationDesign.styleSeekBar(bar);
        Runnable draw = () -> {
            int n = min + bar.getProgress();
            val.setText(n < 0 ? "Use global" : n == 0 ? "Off" : n + unit);
        };
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar b, int n, boolean user) { draw.run(); }
            public void onStartTrackingTouch(SeekBar b) {}
            public void onStopTrackingTouch(SeekBar b) {}
        });
        bar.setProgress(Math.max(0, Math.min(max - min, value - min)));
        draw.run();
        box.addView(bar);
        return bar;
    }

    private TextView sectionLabel(LinearLayout parent, String text) {
        TextView tv = AutomationDesign.eyebrow(ui, text);
        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = Theme.dp(ui, 12);
        lp.bottomMargin = Theme.dp(ui, 4);
        parent.addView(tv, lp);
        return tv;
    }

    /** Per-Step Edit Sheet with only implemented controls. */
    private void edit(int index, Step step) {
        editStep(step, false, changed -> saveStep(index, changed));
    }

    private void saveStep(int index, Step step) {
        if (AutomationManager.active()) return;
        List<Step> steps = AutomationManager.activities();
        if (index >= 0) {
            if (index >= steps.size() || !steps.get(index).id.equals(step.id)) return;
            steps.set(index, step);
        } else {
            if (steps.size() >= AutomationManagerPlan.LIMIT) return;
            steps.add(step.daily() ? 0 : steps.size(), step);
        }
        save(steps);
    }

    private void editStep(Step step, boolean inSet, Consumer<Step> onSave) {
        if (AutomationManager.active()) return;
        if (step.kind == Kind.SET) {
            editSet(step, onSave);
            return;
        }
        if (step.kind == Kind.CONSUMABLES) {
            editConsumables(step.id, step.consumables, onSave);
            return;
        }
        if (!step.daily() && !step.walk()) {
            editAdditionalActivity(step, inSet, onSave);
            return;
        }
        LinearLayout box = column();
        int pad = Theme.dp(ui, 14);
        box.setPadding(pad, Theme.dp(ui, 6), pad, pad);

        final List<CheckBox> tasks = new ArrayList<>();
        final List<TextView> completion = new ArrayList<>();
        final android.widget.EditText routeCycles = new android.widget.EditText(ui);
        final android.widget.EditText stops = new android.widget.EditText(ui);
        final android.widget.EditText distance = new android.widget.EditText(ui);
        final int[] routeCatchVal = {step.routeCatchM};
        final int[] routeSpinVal = {step.routeSpinM};

        if (step.daily()) {
            TextView[] linkVal = new TextView[1];
            AutomationDesign.subRow(ui, box, "Choose daily tasks", linkVal, false, true,
                v -> EzDailiesDialog.show(activity));
            linkVal[0].setText("EZ Button");
        }

        if (step.daily()) {
            sectionLabel(box, "Daily Tasks · Current account");
            TextView hint = new TextView(ui);
            hint.setText("Check tasks to include them. AM skips tasks completed today.");
            hint.setTextColor(AutomationDesign.textMuted());
            hint.setTextSize(12f);
            box.addView(hint);
            for (EzDailies.Step task : EzDailies.ORDER) {
                LinearLayout row = new LinearLayout(ui);
                row.setGravity(Gravity.CENTER_VERTICAL);
                box.addView(row);
                CheckBox check = new CheckBox(ui);
                check.setText(task.label);
                check.setTextSize(12.5f);
                check.setTextColor(AutomationDesign.textPrimary());
                check.setChecked((step.dailyMask & task.bit()) != 0);
                tasks.add(check);
                row.addView(check, new LinearLayout.LayoutParams(0, -2, 1f));
                TextView state = new TextView(ui);
                state.setTextSize(12f);
                completion.add(state);
                row.addView(state);
            }

            // Scoped sub-card for Daily Route overrides (existing routeCatchM / routeSpinM / routeSpeed fields)
            final LinearLayout scoped = column();
            scoped.setPadding(Theme.dp(ui, 11), Theme.dp(ui, 10), Theme.dp(ui, 11), Theme.dp(ui, 10));
            scoped.setBackground(AutomationDesign.tier2Background(ui));
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-1, -2);
            slp.topMargin = Theme.dp(ui, 10);
            box.addView(scoped, slp);

            TextView scopedTitle = new TextView(ui);
            scopedTitle.setText("Daily Route overrides");
            scopedTitle.setTextSize(13f);
            scopedTitle.setTypeface(Theme.medium());
            scopedTitle.setTextColor(AutomationDesign.textPrimary());
            scoped.addView(scopedTitle);

            TextView scopedNote = new TextView(ui);
            scopedNote.setText("Applies only while the Daily Route step runs.");
            scopedNote.setTextSize(11f);
            scopedNote.setTextColor(AutomationDesign.textMuted());
            scopedNote.setPadding(0, Theme.dp(ui, 2), 0, Theme.dp(ui, 8));
            scoped.addView(scopedNote);

            TextView rcLabel = new TextView(ui);
            rcLabel.setText("Area Catch");
            rcLabel.setTextSize(12f);
            rcLabel.setTypeface(Theme.medium());
            rcLabel.setTextColor(AutomationDesign.textPrimary());
            rcLabel.setPadding(0, 0, 0, Theme.dp(ui, 4));
            scoped.addView(rcLabel);

            final int[] catchOptions = {-1, 0, 15, 30, 50};
            String[] catchLabels = {"Global", "Off", "15m", "30m", "50m"};
            int selCatch = 0;
            for (int k = 0; k < catchOptions.length; k++) {
                if (catchOptions[k] == step.routeCatchM) selCatch = k;
            }
            scoped.addView(AutomationDesign.segmentedControl(ui, catchLabels, selCatch,
                choice -> routeCatchVal[0] = catchOptions[choice]));

            TextView rsLabel = new TextView(ui);
            rsLabel.setText("Area Spin");
            rsLabel.setTextSize(12f);
            rsLabel.setTypeface(Theme.medium());
            rsLabel.setTextColor(AutomationDesign.textPrimary());
            rsLabel.setPadding(0, Theme.dp(ui, 8), 0, Theme.dp(ui, 4));
            scoped.addView(rsLabel);

            String[] spinLabels = {"On (Global)", "Off"};
            int selSpin = step.routeSpinM == 0 ? 1 : 0;
            scoped.addView(AutomationDesign.segmentedControl(ui, spinLabels, selSpin,
                choice -> routeSpinVal[0] = choice == 1 ? 0 : -1));

            CheckBox routeCheck = tasks.get(java.util.Arrays.asList(EzDailies.ORDER).indexOf(EzDailies.Step.ROUTE));
            scoped.setVisibility(routeCheck.isChecked() ? View.VISIBLE : View.GONE);
            routeCheck.setOnCheckedChangeListener((button, checked) ->
                scoped.setVisibility(checked ? View.VISIBLE : View.GONE));
        } else {
            TextView stopsLabel = new TextView(ui);
            stopsLabel.setText("Stops per pass (1–" + AutoWalkPlanner.MAX_STOPS + ")");
            stopsLabel.setTextSize(12.5f);
            stopsLabel.setTextColor(AutomationDesign.textPrimary());
            box.addView(stopsLabel);
            stops.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            stops.setSingleLine(true);
            stops.setText(Integer.toString(step.count));
            stops.setContentDescription("Maximum nearby stops");
            box.addView(stops);
            TextView distanceLabel = new TextView(ui);
            distanceLabel.setText("Walking distance cap in meters (0 = no cap)");
            distanceLabel.setTextSize(12.5f);
            distanceLabel.setTextColor(AutomationDesign.textPrimary());
            box.addView(distanceLabel);
            distance.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            distance.setSingleLine(true);
            distance.setText(Integer.toString(step.walkDistanceM));
            distance.setContentDescription("Distance limit in meters");
            box.addView(distance);
            TextView cycleLabel = new TextView(ui);
            cycleLabel.setText("Route passes per plan cycle");
            cycleLabel.setTextSize(12.5f);
            cycleLabel.setTextColor(AutomationDesign.textPrimary());
            box.addView(cycleLabel);
            routeCycles.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
            routeCycles.setSingleLine(true);
            routeCycles.setText(Integer.toString(step.routeCycles));
            routeCycles.setContentDescription("Route cycles");
            box.addView(routeCycles);
        }

        sectionLabel(box, "Activity Overrides · Slide left for global");
        final SeekBar catchM = slider(box, "Catch radius", step.catchM, -1, 50, " m");
        final SeekBar spinM = slider(box, "Spin radius", step.spinM, -1, 80, " m");
        final SeekBar speed = slider(box, "Walk speed", step.speed, -1, 30, " km/h");
        final SeekBar routeSpeed = step.daily()
            ? slider(box, "Route walk speed", step.routeSpeed, -1, 30, " km/h")
            : null;

        final android.widget.EditText timeLimit = addTimeLimit(box, step);

        ScrollView scroll = new ScrollView(ui);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle(step.title())
            .setView(scroll)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        if (step.daily()) {
            Runnable refresh = new Runnable() {
                int previous = -1;
                public void run() {
                    if (!dialog.isShowing()) return;
                    int pending = EzDailies.pending(EzDailies.ALL);
                    if (pending != previous) {
                        previous = pending;
                        for (int i = 0; i < completion.size(); i++) {
                            boolean done = (pending & EzDailies.ORDER[i].bit()) == 0;
                            TextView state = completion.get(i);
                            state.setText(done ? "✓ Completed" : "Pending");
                            state.setTextColor(done ? AutomationDesign.success() : AutomationDesign.textMuted());
                        }
                    }
                    box.postDelayed(this, 1000);
                }
            };
            DialogLifecycle.bind(activity, dialog, () -> box.removeCallbacks(refresh));
            dialog.show();
            Theme.chrome(dialog);
            refresh.run();
        } else {
            show(dialog);
        }
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (AutomationManager.active()) return;
            int minutes = readTimeLimit(timeLimit);
            if (minutes < 0) return;
            int mask = 0;
            for (int i = 0; i < tasks.size(); i++) {
                if (tasks.get(i).isChecked()) mask |= EzDailies.ORDER[i].bit();
            }
            if (step.daily() && mask == 0) {
                tasks.get(0).setError("Select at least one task");
                return;
            }
            int nextRouteCatch = step.daily() ? routeCatchVal[0] : (catchM.getProgress() - 1);
            int nextRouteSpin = step.daily() ? routeSpinVal[0] : (spinM.getProgress() - 1);
            int nextRouteSpeed = routeSpeed != null ? (routeSpeed.getProgress() - 1) : (speed.getProgress() - 1);
            int meters = 0;
            int stopCount = 0;
            int passCount = 1;
            if (step.walk()) {
                try { stopCount = Integer.parseInt(stops.getText().toString().trim()); }
                catch (NumberFormatException invalid) { stopCount = 0; }
                if (stopCount < 1 || stopCount > AutoWalkPlanner.MAX_STOPS) {
                    stops.setError("Enter 1–" + AutoWalkPlanner.MAX_STOPS);
                    return;
                }
                try { passCount = Integer.parseInt(routeCycles.getText().toString().trim()); }
                catch (NumberFormatException invalid) { passCount = 0; }
                if (passCount < 1 || passCount > 999) {
                    routeCycles.setError("Enter 1–999");
                    return;
                }
                try { meters = Integer.parseInt(distance.getText().toString().trim()); }
                catch (NumberFormatException invalid) { meters = -1; }
                if (meters < 0 || meters > 100_000) {
                    distance.setError("Enter 0–100000");
                    return;
                }
            }
            Step changed = new Step(
                step.id, step.kind,
                mask,
                step.walk() ? stopCount : step.count,
                step.walk() ? passCount : 1,
                catchM.getProgress() - 1,
                spinM.getProgress() - 1,
                speed.getProgress() - 1,
                nextRouteCatch,
                nextRouteSpin,
                nextRouteSpeed, meters).withTimeLimit(minutes);
            onSave.accept(changed);
            dialog.dismiss();
        });
    }

    private void editAdditionalActivity(Step step, boolean inSet, Consumer<Step> onSave) {
        LinearLayout box = column();
        int pad = Theme.dp(ui, 16);
        box.setPadding(pad, Theme.dp(ui, 10), pad, pad);
        TextView label = new TextView(ui);
        boolean battle = ManagerBattleOptions.supports(step.kind);
        String quantityLabel = step.kind.quantity;
        if (battle) quantityLabel += inSet ? " per set run" : " per plan cycle";
        label.setText(quantityLabel);
        box.addView(label);
        android.widget.EditText count = new android.widget.EditText(ui);
        count.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        count.setText(Integer.toString(step.count));
        count.setId(View.generateViewId());
        label.setLabelFor(count.getId());
        count.setContentDescription(step.kind.quantity);
        if (step.kind != AutomationManagerPlan.Kind.GIFTS) box.addView(count);
        if (battle && !inSet && AutomationManager.planCycles() != 1) {
            TextView repeats = new TextView(ui);
            int cycles = AutomationManager.planCycles();
            repeats.setText(cycles == 0 ? "The plan repeats until stopped. This limit resets each cycle."
                : "This limit resets on each of the " + cycles + " plan cycles.");
            repeats.setTextColor(AutomationDesign.textMuted());
            box.addView(repeats);
        }

        final android.widget.EditText timeLimit = step.kind.usesDuration() ? null : addTimeLimit(box, step);
        CheckBox returnAfterSniper = new CheckBox(ui);
        if (step.kind == AutomationManagerPlan.Kind.SNIPER) {
            returnAfterSniper.setText("Return to starting position");
            returnAfterSniper.setChecked(step.returnAfterSniper);
            box.addView(returnAfterSniper);
        }
        ManagerBattleOptions options = battle ? new ManagerBattleOptions(activity, box, step) : null;
        CheckBox catchDuringBreak = new CheckBox(ui);
        CheckBox spinDuringBreak = new CheckBox(ui);
        if (step.kind == AutomationManagerPlan.Kind.BREAK) {
            catchDuringBreak.setText("Catch during break");
            catchDuringBreak.setChecked(step.catchM != 0);
            spinDuringBreak.setText("Spin during break");
            spinDuringBreak.setChecked(step.spinM != 0);
            box.addView(catchDuringBreak);
            box.addView(spinDuringBreak);
        } else if (step.kind == AutomationManagerPlan.Kind.GIFTS) {
            catchDuringBreak.setText("Open gifts when the bag is full");
            catchDuringBreak.setChecked(step.catchM != 0);
            spinDuringBreak.setText("Pin postcards");
            spinDuringBreak.setChecked(step.spinM != 0);
            box.addView(catchDuringBreak);
            box.addView(spinDuringBreak);
        } else if (!battle) {
            if (step.kind == AutomationManagerPlan.Kind.ROUTE) {
                TextView routeNote = new TextView(ui);
                routeNote.setText("The route count is set above. AM starts eligible in-game Routes automatically.");
                routeNote.setTextSize(12f);
                routeNote.setTextColor(AutomationDesign.textMuted());
                box.addView(routeNote);
            } else {
                Button settings = new Button(ui);
                settings.setAllCaps(false);
                settings.setText("Open " + step.title() + " settings");
                settings.setOnClickListener(v -> {
                    switch (step.kind) {
                        case SCANNER: ShinyScanner.show(activity); break;
                        case SNIPER: ShundoSniper.show(activity); break;
                        default: break;
                    }
                });
                box.addView(settings);
            }
        }

        ScrollView content = new ScrollView(ui);
        content.addView(box);
        AlertDialog dialog = new AlertDialog.Builder(ui)
            .setTitle(step.title())
            .setView(content)
            .setNegativeButton("Cancel", null)
            .setPositiveButton("Save", null)
            .create();
        show(dialog);
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v -> {
            if (AutomationManager.active()) return;
            int minutes = readTimeLimit(timeLimit);
            if (minutes < 0) return;
            int quantity;
            try { quantity = Integer.parseInt(count.getText().toString().trim()); }
            catch (NumberFormatException invalid) { quantity = 0; }
            if (quantity < 1 || quantity > step.kind.maxCount) {
                count.setError("Enter 1–" + step.kind.maxCount);
                return;
            }
            boolean isBreak = step.kind == AutomationManagerPlan.Kind.BREAK;
            boolean laneChoices = isBreak || step.kind == AutomationManagerPlan.Kind.GIFTS;
            Step changed = new Step(step.id, step.kind, 0, quantity, false,
                laneChoices && !catchDuringBreak.isChecked() ? 0 : -1,
                laneChoices && !spinDuringBreak.isChecked() ? 0 : -1, isBreak ? 0 : -1, -1, -1, -1).withTimeLimit(minutes)
                .withSniperReturn(returnAfterSniper.isChecked());
            if (options != null) {
                try { changed = changed.withOptions(options.save(quantity)); }
                catch (IllegalArgumentException invalid) {
                    Toast.makeText(ui, invalid.getMessage(), Toast.LENGTH_LONG).show();
                    return;
                }
            }
            onSave.accept(changed);
            dialog.dismiss();
        });
    }

    private android.widget.EditText addTimeLimit(LinearLayout box, Step step) {
        TextView label = new TextView(ui);
        label.setText("Time limit in minutes (0 = no limit)");
        box.addView(label);
        android.widget.EditText input = new android.widget.EditText(ui);
        input.setId(View.generateViewId());
        label.setLabelFor(input.getId());
        input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER);
        input.setText(Integer.toString(step.timeLimitMinutes));
        box.addView(input);
        return input;
    }

    private int readTimeLimit(android.widget.EditText input) {
        if (input == null) return 0;
        String text = input.getText().toString().trim();
        if (text.isEmpty()) return 0;
        int minutes;
        try { minutes = Integer.parseInt(text); }
        catch (NumberFormatException invalid) { minutes = -1; }
        if (minutes >= 0 && minutes <= AutomationManagerPlan.MAX_TIME_LIMIT_MINUTES) return minutes;
        input.setError("Enter 0–" + AutomationManagerPlan.MAX_TIME_LIMIT_MINUTES);
        return -1;
    }
}
