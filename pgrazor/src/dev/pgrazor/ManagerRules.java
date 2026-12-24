package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.Switch;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.function.Supplier;

/**
 * 3-tier container layout for Automation Manager:
 * <ul>
 *   <li>Master Tier-1 {@code GLOBAL SETTINGS} card with the 3 real Tier-2 collapsible sub-cards
 *       ({@code Catch & spin}, {@code Walk speed}, {@code Controls & cooldown}), all defaulting to
 *       collapsed.</li>
 *   <li>Master Tier-1 {@code ACTIVITIES} card with an inline teal {@code + Add} pill on its header
 *       bar.</li>
 * </ul>
 */
final class ManagerRules {
    static SharedPreferences layout(Context ui) {
        return ui.getSharedPreferences("am-layout-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
    }

    private final SharedPreferences store;
    private final List<Group> groups = new ArrayList<>();
    private final List<TextView> eyebrows = new ArrayList<>();
    final Group global, area, spinManager, speed, controls, items, autoTag, screenOverlays, activities;
    final TextView activitiesAddPill;
    final TextView activitiesCyclesPill;
    private Boolean cyclesAccent;

    ManagerRules(LinearLayout parent, Runnable onAddActivity) {
        this(parent, onAddActivity, null);
    }

    ManagerRules(LinearLayout parent, Runnable onAddActivity, Runnable onPickCycles) {
        Context ui = parent.getContext();
        store = layout(ui);

        TextView globalEyebrow = AutomationDesign.eyebrow(ui, "Global Settings · Shared defaults");
        LinearLayout.LayoutParams gep = new LinearLayout.LayoutParams(-1, -2);
        gep.leftMargin = Theme.dp(ui, 4);
        gep.bottomMargin = Theme.dp(ui, 6);
        parent.addView(globalEyebrow, gep);
        eyebrows.add(globalEyebrow);

        global = new Group(parent, "global", "Global Settings", "Shared defaults for all activities", true, -1, null, null);
        // Real Global Settings sections — all default to collapsed!
        area = new Group(global.content, "catch-spin", "Catch & spin", null, false,
            AutomationDesign.SectionIcon.KIND_CATCH, null, null);
        spinManager = new Group(global.content, "spin-manager", "Spin Manager", null, false,
            AutomationDesign.SectionIcon.KIND_BREAKS, null, null);
        spinManager.addHeaderToggle("Enable Spin Manager");
        speed = new Group(global.content, "walk-speed", "Walk speed", null, false,
            AutomationDesign.SectionIcon.KIND_WALK, null, null);
        controls = new Group(global.content, "controls", "Controls & cooldown", null, false,
            AutomationDesign.SectionIcon.KIND_BREAKS, null, null);
        items = new Group(global.content, "inventory-items", "Inventory items", null, false,
            AutomationDesign.SectionIcon.KIND_BAG, null, null);
        autoTag = new Group(global.content, "auto-tag", "Auto-tag catches", null, false,
            AutomationDesign.SectionIcon.KIND_LINKS, null, null);
        screenOverlays = new Group(global.content, "screen-overlays", "Screen overlays", null, false,
            AutomationDesign.SectionIcon.KIND_BREAKS, null, null);

        TextView actEyebrow = AutomationDesign.eyebrow(ui, "Activities · Execution order");
        LinearLayout.LayoutParams aep = new LinearLayout.LayoutParams(-1, -2);
        aep.leftMargin = Theme.dp(ui, 4);
        aep.topMargin = Theme.dp(ui, 6);
        aep.bottomMargin = Theme.dp(ui, 6);
        parent.addView(actEyebrow, aep);
        eyebrows.add(actEyebrow);

        activities = new Group(parent, "activities", "Activities", "Drag to prioritize", true, -1, onAddActivity, onPickCycles);
        activitiesAddPill = activities.headerAction;
        activitiesCyclesPill = activities.headerCycles;

        global.update("7 sections", false);
    }

    /** Re-applies 3-tier surfaces, borders, icon badges, pills, and eyebrows after Theme.style(). */
    void applyTheme() {
        for (TextView e : eyebrows) e.setTextColor(AutomationDesign.textEyebrow());
        for (Group g : groups) g.draw();
        cyclesAccent = null;
    }

    void refreshVisibleDetails() {
        items.refreshContent();
        autoTag.refreshContent();
    }

    /** Expands matching Global Settings cards when filtering via search. */
    void filter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Group[] sections = {area, spinManager, speed, controls, items, autoTag, screenOverlays};
        if (q.isEmpty()) {
            global.card.setVisibility(View.VISIBLE);
            for (Group g : sections) {
                g.card.setVisibility(View.VISIBLE);
                g.draw();
            }
            refreshVisibleDetails();
            return;
        }
        boolean any = false;
        for (Group g : sections) {
            boolean match = g.matches(q);
            g.card.setVisibility(match ? View.VISIBLE : View.GONE);
            if (match) {
                any = true;
                g.setTempExpanded(true);
            }
        }
        global.card.setVisibility(any ? View.VISIBLE : View.GONE);
        if (any) global.setTempExpanded(true);
        refreshVisibleDetails();
    }

    void resetTempFilter() {
        for (Group g : groups) g.tempExpanded = null;
        filter("");
    }

    final class Group {
        final LinearLayout content;
        final LinearLayout card;
        final TextView headerAction;
        final TextView headerCycles;
        Switch headerToggle;
        private final String key;
        private final String titleText;
        private final boolean outer;
        private final LinearLayout header;
        private final AutomationDesign.SectionIcon icon;
        private final TextView name;
        private final TextView subtitleView;
        private final TextView summary;
        private final SettingsUi.Chevron chevron;
        private boolean summaryWarning;
        private boolean summaryMuted;
        private Boolean tempExpanded;
        private Supplier<Runnable> contentBuilder;
        private Runnable contentRefresh;
        private final StringBuilder searchKeywords = new StringBuilder();

        Group(LinearLayout parent, String key, String title, String subtitle,
              boolean outer, int iconKind, Runnable headerAddClick, Runnable headerCyclesClick) {
            this.key = key;
            this.titleText = title;
            this.outer = outer;
            Context ui = parent.getContext();

            card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = Theme.dp(ui, outer ? 10 : 8);
            parent.addView(card, params);

            header = new LinearLayout(ui);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            int padH = Theme.dp(ui, outer ? 13 : 11);
            int padV = Theme.dp(ui, AutomationManagerDialog.phoneLayout(ui) ? 6 : outer ? 11 : 10);
            header.setPadding(padH, padV, padH, padV);
            header.setMinimumHeight(Theme.dp(ui, outer ? 50 : 48));
            header.setClickable(true);
            header.setFocusable(true);
            card.addView(header);

            if (iconKind >= 0) {
                icon = new AutomationDesign.SectionIcon(ui, iconKind);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ui, 28), Theme.dp(ui, 28));
                ilp.rightMargin = Theme.dp(ui, 10);
                header.addView(icon, ilp);
            } else {
                icon = null;
            }

            LinearLayout titleCol = new LinearLayout(ui);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            name = new TextView(ui);
            name.setText(title);
            name.setTextSize(outer && !AutomationManagerDialog.phoneLayout(ui) ? 15f : 13.5f);
            name.setTypeface(Theme.medium());
            name.setSingleLine(true);
            name.setEllipsize(TextUtils.TruncateAt.END);
            titleCol.addView(name);
            if (subtitle != null && !subtitle.isEmpty()) {
                subtitleView = new TextView(ui);
                subtitleView.setText(subtitle);
                subtitleView.setTextSize(11.5f);
                subtitleView.setSingleLine(true);
                subtitleView.setEllipsize(TextUtils.TruncateAt.END);
                subtitleView.setPadding(0, Theme.dp(ui, 1), 0, 0);
                titleCol.addView(subtitleView);
            } else {
                subtitleView = null;
            }
            header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

            if (headerCyclesClick != null) {
                headerCycles = AutomationDesign.mutedPill(ui, "∞");
                headerCycles.setTextSize(11.5f);
                headerCycles.setPadding(Theme.dp(ui, 9), Theme.dp(ui, 5), Theme.dp(ui, 9), Theme.dp(ui, 5));
                headerCycles.setContentDescription("Plan cycles (0 = unlimited)");
                headerCycles.setClickable(true);
                headerCycles.setFocusable(true);
                headerCycles.setOnClickListener(v -> headerCyclesClick.run());
                LinearLayout.LayoutParams clp = new LinearLayout.LayoutParams(-2, -2);
                clp.leftMargin = Theme.dp(ui, 4);
                clp.rightMargin = Theme.dp(ui, 2);
                header.addView(headerCycles, clp);
            } else {
                headerCycles = null;
            }

            if (headerAddClick != null) {
                headerAction = AutomationDesign.tealPill(ui, "+ Add");
                headerAction.setTextSize(12f);
                headerAction.setPadding(Theme.dp(ui, 10), Theme.dp(ui, 5), Theme.dp(ui, 10), Theme.dp(ui, 5));
                headerAction.setClickable(true);
                headerAction.setFocusable(true);
                headerAction.setOnClickListener(v -> headerAddClick.run());
                LinearLayout.LayoutParams alp = new LinearLayout.LayoutParams(-2, -2);
                alp.leftMargin = Theme.dp(ui, 4);
                alp.rightMargin = Theme.dp(ui, 4);
                header.addView(headerAction, alp);
            } else {
                headerAction = null;
            }

            summary = outer && headerAddClick != null
                ? AutomationDesign.mutedPill(ui, "")
                : AutomationDesign.tealPill(ui, "");
            LinearLayout.LayoutParams slp = new LinearLayout.LayoutParams(-2, -2);
            slp.leftMargin = Theme.dp(ui, 6);
            slp.rightMargin = Theme.dp(ui, 6);
            header.addView(summary, slp);

            chevron = new SettingsUi.Chevron(ui);
            header.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(ui, 15), Theme.dp(ui, 15)));

            content = new LinearLayout(ui);
            content.setOrientation(LinearLayout.VERTICAL);
            if (outer) {
                content.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 2), Theme.dp(ui, 12), Theme.dp(ui, 12));
            } else {
                content.setPadding(Theme.dp(ui, 12), Theme.dp(ui, 4), Theme.dp(ui, 12), Theme.dp(ui, 12));
            }
            card.addView(content);

            header.setOnClickListener(v -> {
                boolean next = content.getVisibility() != View.VISIBLE;
                tempExpanded = null;
                store.edit().putBoolean(key, next).apply();
                draw();
                if (this == global) refreshVisibleDetails();
                else refreshContent();
            });
            groups.add(this);
            draw();
        }

        Switch addHeaderToggle(String description) {
            Context ui = header.getContext();
            boolean phone = AutomationManagerDialog.phoneLayout(ui);
            if (phone) {
                int padH = Theme.dp(ui, 9);
                header.setPadding(padH, header.getPaddingTop(), padH, header.getPaddingBottom());
                if (icon != null) {
                    LinearLayout.LayoutParams ilp = (LinearLayout.LayoutParams) icon.getLayoutParams();
                    ilp.width = Theme.dp(ui, 26);
                    ilp.height = Theme.dp(ui, 26);
                    ilp.rightMargin = Theme.dp(ui, 6);
                }
                summary.setPadding(Theme.dp(ui, 5), summary.getPaddingTop(),
                    Theme.dp(ui, 5), summary.getPaddingBottom());
                LinearLayout.LayoutParams slp = (LinearLayout.LayoutParams) summary.getLayoutParams();
                slp.leftMargin = Theme.dp(ui, 3);
                slp.rightMargin = Theme.dp(ui, 3);
            }
            Switch toggle = new Switch(ui);
            toggle.setContentDescription(description);
            toggle.setShowText(false);
            toggle.setText("");
            toggle.setPadding(0, 0, 0, 0);
            toggle.setMinimumWidth(0);
            toggle.setMinimumHeight(Theme.dp(ui, 32));
            toggle.setSwitchMinWidth(Theme.dp(ui, phone ? 32 : 40));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = 0;
            tlp.rightMargin = Theme.dp(ui, phone ? 3 : 6);
            header.addView(toggle, header.indexOfChild(chevron), tlp);
            headerToggle = toggle;
            draw();
            return toggle;
        }

        void addSearchKeywords(String keywords) {
            if (keywords != null) searchKeywords.append(' ').append(keywords.toLowerCase(Locale.ROOT));
        }

        void buildContentOnOpen(Supplier<Runnable> builder) {
            contentBuilder = builder;
        }

        private void refreshContent() {
            if (!content.isShown()) return;
            if (contentBuilder != null) {
                contentRefresh = contentBuilder.get();
                contentBuilder = null;
                Theme.style(content);
            }
            if (contentRefresh != null) contentRefresh.run();
        }

        boolean matches(String q) {
            return titleText.toLowerCase(Locale.ROOT).contains(q)
                || searchKeywords.toString().contains(q);
        }

        void setTempExpanded(boolean open) {
            tempExpanded = open;
            draw();
        }

        boolean isOpen() {
            if (tempExpanded != null) return tempExpanded;
            // All Global Settings sub-cards default to collapsed; Activities defaults to expanded so the queue is scannable.
            boolean fallback = "activities".equals(key);
            return store.getBoolean(key, fallback);
        }

        void draw() {
            Context ui = card.getContext();
            boolean open = isOpen();
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.open = open;
            chevron.invalidate();
            if (icon != null) icon.applyTheme();
            if (headerToggle != null) Theme.styleSwitch(headerToggle);
            if (outer) {
                card.setBackground(AutomationDesign.tier1Background(ui));
                name.setTextColor(AutomationDesign.textPrimary());
                if (subtitleView != null) subtitleView.setTextColor(AutomationDesign.textMuted());
                header.setBackground(Theme.rowRipple(ui));
                if (headerAction != null) {
                    AutomationDesign.stylePill(ui, headerAction,
                        AutomationDesign.teal(), AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke());
                }
                AutomationDesign.stylePill(ui, summary,
                    AutomationDesign.textMuted(), AutomationDesign.tier2Card(), AutomationDesign.tier2Stroke());
            } else {
                GradientDrawable bg = AutomationDesign.tier2Background(ui);
                card.setBackground(bg);
                name.setTextColor(AutomationDesign.textPrimary());
                if (subtitleView != null) subtitleView.setTextColor(AutomationDesign.textMuted());
                header.setBackground(Theme.rowRipple(ui));
                if (summaryWarning) {
                    AutomationDesign.stylePill(ui, summary,
                        AutomationDesign.amber(), AutomationDesign.amberSoft(), AutomationDesign.amberStroke());
                } else if (summaryMuted) {
                    AutomationDesign.stylePill(ui, summary,
                        AutomationDesign.textMuted(), AutomationDesign.tier1Card(), AutomationDesign.tier2Stroke());
                } else {
                    AutomationDesign.stylePill(ui, summary,
                        AutomationDesign.teal(), AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke());
                }
            }
            summary.setVisibility(TextUtils.isEmpty(summary.getText()) ? View.GONE : View.VISIBLE);
        }

        void update(String text, boolean warning) {
            update(text, warning, false);
        }

        void update(String text, boolean warning, boolean muted) {
            boolean changed = !text.contentEquals(summary.getText())
                || summaryWarning != warning || summaryMuted != muted;
            summaryWarning = warning;
            summaryMuted = muted;
            if (!text.contentEquals(summary.getText())) summary.setText(text);
            summary.setVisibility(text.isEmpty() ? View.GONE : View.VISIBLE);
            if (changed) draw();
        }
    }

    void refresh() {
        int count = AutomationManager.activities().size();
        activities.update(count == 0 ? "0" : String.valueOf(count), false);
        if (activitiesCyclesPill != null) {
            boolean running = AutomationManager.active();
            int target = AutomationManager.planCycles();
            int cur = AutomationManager.currentCycle();
            String label = running && count > 0
                ? cur + "/" + (target <= 0 ? "∞" : target + "×")
                : AutomationManagerPreferences.formatPlanCycles(target);
            if (!label.contentEquals(activitiesCyclesPill.getText())) activitiesCyclesPill.setText(label);
            activitiesCyclesPill.setAlpha(running ? 0.85f : 1f);
            boolean accent = target > 0 || (running && count > 0);
            if (cyclesAccent == null || cyclesAccent != accent) {
                cyclesAccent = accent;
                AutomationDesign.stylePill(activitiesCyclesPill.getContext(), activitiesCyclesPill,
                    accent ? AutomationDesign.teal() : AutomationDesign.textMuted(),
                    accent ? AutomationDesign.tealSoft() : AutomationDesign.tier2Card(),
                    accent ? AutomationDesign.tealSoftStroke() : AutomationDesign.tier2Stroke());
            }
        }
        if (activitiesAddPill != null) {
            boolean canAdd = !AutomationManager.active() && count < AutomationManagerPlan.LIMIT;
            activitiesAddPill.setVisibility(canAdd ? View.VISIBLE : View.GONE);
        }
        boolean shiny = ShinyScanner.managed();
        int catchM = AutomationManager.savedAutoAreaCatchRadiusM();
        int spinM = AutomationManager.savedAutoAreaSpinRadiusM();
        String catchText = catchM == 0 ? "Off" : catchM + "m";
        String spinText = spinM == 0 ? "Off" : spinM + "m";
        area.update(shiny && catchM > 0 ? "Paused · " + spinText : catchText + " / " + spinText,
            shiny && catchM > 0);
        speed.update(AutomationManager.randomizeWalkSpeed()
            ? AutomationManager.walkSpeedRandomMinKmh() + "–" + AutomationManager.walkSpeedRandomMaxKmh() + " km/h"
            : AutomationManagerPreferences.formatWalkSpeed(AutomationManager.savedWalkSpeedKmh()), false);
        controls.update(AutomationManager.pauseDuringCooldown() ? "Pause on CD" : "No pause", false);
        int activeItems = AutomationManager.activeBoostCount();
        int bagUsed = Control.itemBagOccupiedCount();
        int bagMax = Control.itemBagMax();
        int planned = Control.inventory.enabled ? 0 : Control.itemRulesPlannedSpace(Control.savedItemRules());
        boolean warn = (bagMax > 0 && (bagUsed >= bagMax * 0.9f || planned > bagMax));
        StringBuilder itemSummary = new StringBuilder();
        if (bagUsed >= 0 && bagMax > 0) itemSummary.append(bagUsed).append('/').append(bagMax);
        else if (bagUsed >= 0) itemSummary.append(bagUsed).append(" items");
        if (activeItems > 0) {
            if (itemSummary.length() > 0) itemSummary.append(" · ");
            itemSummary.append(activeItems).append(" on");
        }
        items.update(itemSummary.length() == 0 ? "Bag" : itemSummary.toString(), warn);
        autoTag.update(AutomationManager.autoTagSummaryText(), false);
    }
}
