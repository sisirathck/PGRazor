package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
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

/** Collapsible groups on the Automation Manager settings page. */
final class ManagerRules {
    static SharedPreferences layout(Context ui) {
        return ui.getSharedPreferences("am-layout-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
    }

    private final SharedPreferences store;
    private final List<Group> groups = new ArrayList<>();
    final Group global, area, spinManager, speed, controls, items, autoTag, screenOverlays, amBar, activities, multiAccount;
    final TextView activitiesAddPill;
    final TextView activitiesCyclesPill;
    private Boolean cyclesAccent;

    ManagerRules(LinearLayout parent, Runnable onAddActivity) {
        this(parent, onAddActivity, null);
    }

    ManagerRules(LinearLayout parent, Runnable onAddActivity, Runnable onPickCycles) {
        Context ui = parent.getContext();
        store = layout(ui);

        global = new Group(parent, "global", "Global Settings", "Shared defaults for all activities", true, -1, null, null);
        // Remember each section's expansion independently.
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
        amBar = new Group(global.content, "am-floating-bar", "AM floating bar", null, false,
            AutomationDesign.SectionIcon.KIND_LINKS, null, null);

        activities = new Group(parent, "activities", "Activities", "Drag to prioritize", true, -1, onAddActivity, onPickCycles);
        activitiesAddPill = activities.headerAction;
        activitiesCyclesPill = activities.headerCycles;

        multiAccount = new Group(parent, "multi-account", "Multi-Account", "Run plan across ordered profiles", true, -1, null, null);
        multiAccount.addHeaderToggle("Enable Multi-Account");
    }

    /** Re-applies the settings palette after a theme change. */
    void applyTheme() {
        for (Group g : groups) g.draw();
        cyclesAccent = null;
    }

    void refreshVisibleDetails() {
        items.refreshContent();
        autoTag.refreshContent();
        amBar.refreshContent();
        multiAccount.refreshContent();
    }

    /** Expands matching Global Settings cards when filtering via search. */
    void filter(String query) {
        String q = query == null ? "" : query.trim().toLowerCase(Locale.ROOT);
        Group[] sections = {area, spinManager, speed, controls, items, autoTag, screenOverlays, amBar};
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
            params.bottomMargin = Theme.dp(ui, outer ? 14 : 8);
            parent.addView(card, params);

            header = new LinearLayout(ui);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(Theme.dp(ui, outer ? 4 : 12), Theme.dp(ui, 10),
                Theme.dp(ui, outer ? 4 : 10), Theme.dp(ui, 10));
            header.setMinimumHeight(Theme.dp(ui, SettingsUi.rowMinHeight(ui)));
            header.setClickable(true);
            header.setFocusable(true);
            card.addView(header);

            if (iconKind >= 0) {
                icon = new AutomationDesign.SectionIcon(ui, iconKind);
                LinearLayout.LayoutParams ilp = new LinearLayout.LayoutParams(Theme.dp(ui, 40), Theme.dp(ui, 40));
                ilp.rightMargin = Theme.dp(ui, 10);
                header.addView(icon, ilp);
            } else {
                icon = null;
            }

            LinearLayout titleCol = new LinearLayout(ui);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            name = new TextView(ui);
            name.setText(title);
            name.setTextSize(outer ? 16f : Theme.TYPE_BODY);
            name.setTypeface(Theme.medium());
            name.setIncludeFontPadding(false);
            titleCol.addView(name);
            if (subtitle != null && !subtitle.isEmpty()) {
                subtitleView = new TextView(ui);
                subtitleView.setText(subtitle);
                subtitleView.setTextSize(11.5f);
                subtitleView.setIncludeFontPadding(false);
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

            summary = SettingsUi.caption(ui, "");
            summary.setPadding(0, Theme.dp(ui, 3), 0, 0);
            titleCol.addView(summary, new LinearLayout.LayoutParams(-1, -2));

            chevron = new SettingsUi.Chevron(ui);
            header.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(ui, 22), Theme.dp(ui, 22)));

            content = new LinearLayout(ui);
            content.setOrientation(LinearLayout.VERTICAL);
            if (!outer) {
                content.setPadding(Theme.dp(ui, 4), 0, Theme.dp(ui, 4), Theme.dp(ui, 8));
                content.setShowDividers(LinearLayout.SHOW_DIVIDER_BEGINNING);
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
            Switch toggle = new Switch(ui);
            toggle.setContentDescription(description);
            toggle.setShowText(false);
            toggle.setText("");
            toggle.setPadding(0, 0, 0, 0);
            toggle.setMinimumWidth(0);
            toggle.setMinimumHeight(Theme.dp(ui, 32));
            toggle.setSwitchMinWidth(Theme.dp(ui, 40));
            LinearLayout.LayoutParams tlp = new LinearLayout.LayoutParams(-2, -2);
            tlp.leftMargin = 0;
            tlp.rightMargin = Theme.dp(ui, 8);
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
            card.setBackground(outer ? null : SettingsUi.cardBackground(ui));
            header.setBackground(SettingsUi.pressable(ui));
            name.setTextColor(Theme.ink());
            if (subtitleView != null) subtitleView.setTextColor(Theme.muted());
            if (!outer) content.setDividerDrawable(SettingsUi.hairline(ui));
            if (headerAction != null) {
                AutomationDesign.stylePill(ui, headerAction,
                    AutomationDesign.teal(), AutomationDesign.tealSoft(), AutomationDesign.tealSoftStroke());
            }
            summary.setTextColor(summaryWarning ? AutomationDesign.amber()
                : summaryMuted || outer ? Theme.muted() : Theme.accent());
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
        activities.update(count == 0 ? "" : count + (count == 1 ? " activity" : " activities"), false);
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
        controls.update((AutomationManager.pauseDuringCooldown() ? "Pause on CD" : "No pause")
            + " · Team: " + AutomationManager.autoTeamMode().label, false);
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
        if (!AutomationManager.showActionButton()) {
            amBar.update(AutomationManager.autoResume() ? "Hidden · Auto-resume" : "Hidden", false, true);
        } else {
            String cornerLabel = AutomationManagerPreferences.formatAmBarCorner(AutomationManager.amBarCorner());
            String modePart;
            if (!AutomationManager.amBarExpanded()) {
                modePart = "Pill";
            } else if (!AutomationManager.amBarShowShortcuts()) {
                modePart = "No shortcuts";
            } else {
                int iconCount = AutomationManager.enabledBarIcons().size();
                modePart = iconCount + (iconCount == 1 ? " icon" : " icons");
            }
            String barSummary = "Shown · " + cornerLabel + " · " + modePart
                + " · " + AutomationManager.amBarScale() + "%";
            if (AutomationManager.autoResume()) barSummary += " · Auto-resume";
            amBar.update(barSummary, AutomationManager.resumePending(), false);
        }
    }
}
