package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.util.ArrayList;
import java.util.List;

/** Shared manager defaults, separate from the ordered activity cards. */
final class ManagerRules {
    static SharedPreferences layout(Context ui) {
        return ui.getSharedPreferences("am-layout-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
    }

    private final SharedPreferences store;
    private final List<Group> groups = new ArrayList<>();
    final Group global, area, speed, controls, activities;

    ManagerRules(LinearLayout parent) {
        store = layout(parent.getContext());
        global = new Group(parent, "global", "Global Settings", "Shared defaults for all activities", true, false);
        area = new Group(global.content, "catch-spin", "Catch & spin", null, false, false);
        speed = new Group(global.content, "walk-speed", "Walk speed", null, false, true);
        controls = new Group(global.content, "controls", "Controls & cooldown", null, false, true);
        activities = new Group(parent, "activities", "Activities", "Ordered sequence", true, false);
        global.update("3 sections");
    }

    /** Re-applies surface, text, border, and chevron colours after {@link Theme#style}. */
    void applyTheme() {
        for (Group g : groups) g.draw();
    }

    final class Group {
        final LinearLayout content;
        private final String key;
        private final boolean outer;
        private final LinearLayout card;
        private final LinearLayout header;
        private final View divider;
        private final TextView name;
        private final TextView summary;
        private final SettingsUi.Chevron chevron;

        Group(LinearLayout parent, String key, String title, String subtitle, boolean outer, boolean showTopDivider) {
            this.key = key;
            this.outer = outer;
            Context ui = parent.getContext();
            int padH = Theme.dp(ui, outer ? 14 : 16);
            int padV = Theme.dp(ui, outer ? 12 : 12);

            card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            if (outer) params.bottomMargin = Theme.dp(ui, 12);
            parent.addView(card, params);

            if (showTopDivider) {
                divider = new View(ui);
                LinearLayout.LayoutParams dlp = new LinearLayout.LayoutParams(-1, Math.max(1, Theme.dp(ui, 1)));
                dlp.leftMargin = Theme.dp(ui, 16);
                dlp.rightMargin = Theme.dp(ui, 16);
                card.addView(divider, dlp);
            } else {
                divider = null;
            }

            header = new LinearLayout(ui);
            header.setOrientation(LinearLayout.HORIZONTAL);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(padH, padV, padH, padV);
            header.setMinimumHeight(Theme.dp(ui, outer ? 52 : 48));
            header.setClickable(true);
            header.setFocusable(true);
            card.addView(header);

            LinearLayout titleCol = new LinearLayout(ui);
            titleCol.setOrientation(LinearLayout.VERTICAL);
            name = new TextView(ui);
            name.setText(title);
            name.setTextSize(outer ? 15 : 14);
            name.setTypeface(Theme.medium());
            titleCol.addView(name);
            if (subtitle != null && !subtitle.isEmpty()) {
                TextView sub = new TextView(ui);
                sub.setText(subtitle);
                sub.setTextSize(11.5f);
                sub.setTextColor(Theme.muted());
                sub.setPadding(0, Theme.dp(ui, 1), 0, 0);
                titleCol.addView(sub);
            }
            header.addView(titleCol, new LinearLayout.LayoutParams(0, -2, 1f));

            summary = new TextView(ui);
            summary.setTextSize(12);
            summary.setTypeface(outer ? android.graphics.Typeface.DEFAULT : Theme.medium());
            summary.setMaxLines(1);
            summary.setEllipsize(TextUtils.TruncateAt.END);
            summary.setPadding(Theme.dp(ui, 8), 0, Theme.dp(ui, 8), 0);
            header.addView(summary, new LinearLayout.LayoutParams(-2, -2));

            chevron = new SettingsUi.Chevron(ui);
            header.addView(chevron, new LinearLayout.LayoutParams(Theme.dp(ui, 16), Theme.dp(ui, 16)));

            content = new LinearLayout(ui);
            content.setOrientation(LinearLayout.VERTICAL);
            if (outer) {
                content.setPadding(0, 0, 0, Theme.dp(ui, 6));
            } else {
                content.setPadding(Theme.dp(ui, 16), Theme.dp(ui, 2), Theme.dp(ui, 16), Theme.dp(ui, 14));
            }
            card.addView(content);

            header.setOnClickListener(v -> {
                boolean next = content.getVisibility() != View.VISIBLE;
                store.edit().putBoolean(key, next).apply();
                draw();
            });
            groups.add(this);
            draw();
        }

        void draw() {
            Context ui = card.getContext();
            boolean open = store.getBoolean(key, false);
            content.setVisibility(open ? View.VISIBLE : View.GONE);
            chevron.open = open;
            chevron.invalidate();
            if (divider != null) {
                divider.setBackgroundColor(Theme.border());
            }
            if (outer) {
                GradientDrawable bg = new GradientDrawable();
                bg.setCornerRadius(Theme.dp(ui, Theme.RADIUS_CARD));
                bg.setColor(Theme.raised());
                bg.setStroke(Math.max(1, Theme.dp(ui, 1)), Theme.border());
                card.setBackground(bg);
                name.setTextColor(Theme.ink());
                summary.setTextColor(Theme.muted());
                header.setBackground(Theme.rowRipple(ui));
            } else {
                card.setBackgroundColor(Color.TRANSPARENT);
                name.setTextColor(open ? Theme.ink() : Theme.ink());
                summary.setTextColor(open ? Theme.accent() : Theme.muted());
                header.setBackground(Theme.rowRipple(ui));
            }
        }

        void update(String text) {
            if (!text.contentEquals(summary.getText())) summary.setText(text);
        }
    }

    void refresh() {
        int count = AutomationManager.activities().size();
        activities.update(count == 0 ? "None" : count + (count == 1 ? " step" : " steps"));
        area.update(AutomationManagerPreferences.formatAutoAreaCatch(AutomationManager.savedAutoAreaCatchRadiusM())
            + " / " + AutomationManagerPreferences.formatAutoAreaSpin(AutomationManager.savedAutoAreaSpinRadiusM()));
        speed.update(AutomationManager.randomizeWalkSpeed()
            ? AutomationManager.walkSpeedRandomMinKmh() + "–" + AutomationManager.walkSpeedRandomMaxKmh() + " km/h"
            : AutomationManagerPreferences.formatWalkSpeed(AutomationManager.savedWalkSpeedKmh()));
        controls.update(AutomationManager.pauseDuringCooldown() ? "Pause on cooldown" : "No pause");
    }
}
