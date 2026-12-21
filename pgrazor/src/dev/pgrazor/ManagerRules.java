package dev.pgrazor;

import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;

/** Shared manager defaults, separate from the ordered activity cards. */
final class ManagerRules {
    static SharedPreferences layout(Context ui) {
        return ui.getSharedPreferences("am-layout-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
    }

    private final SharedPreferences store;
    final Group global, area, speed, controls, activities;

    ManagerRules(LinearLayout parent) {
        store = layout(parent.getContext());
        global = new Group(parent, "global", "Global Settings", true);
        area = new Group(global.content, "catch-spin", "Catch & spin");
        speed = new Group(global.content, "walk-speed", "Walk speed");
        controls = new Group(global.content, "controls", "Controls & cooldown");
        activities = new Group(parent, "activities", "Activities", true);
        global.update("3 sections");
    }

    final class Group {
        final LinearLayout content;
        private final TextView summary;

        Group(LinearLayout parent, String key, String title) {
            this(parent, key, title, false);
        }

        Group(LinearLayout parent, String key, String title, boolean outer) {
            Context ui = parent.getContext();
            int pad = Theme.dp(ui, 14);
            LinearLayout card = new LinearLayout(ui);
            card.setOrientation(LinearLayout.VERTICAL);
            LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
            params.bottomMargin = Theme.dp(ui, 10);
            parent.addView(card, params);

            LinearLayout header = new LinearLayout(ui);
            header.setGravity(Gravity.CENTER_VERTICAL);
            header.setPadding(pad, pad, pad, pad);
            header.setMinimumHeight(Theme.dp(ui, 54));
            header.setFocusable(true);
            card.addView(header);
            TextView name = new TextView(ui);
            name.setText(title);
            if (outer) {
                name.setTextSize(17);
                name.setTextColor(Theme.accent());
            }
            name.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
            header.addView(name, new LinearLayout.LayoutParams(0, -2, 1));
            summary = new TextView(ui);
            summary.setTextColor(Theme.muted());
            summary.setTextSize(13);
            summary.setMaxWidth(Theme.dp(ui, 150));
            header.addView(summary);
            TextView arrow = new TextView(ui);
            arrow.setPadding(pad, 0, 0, 0);
            header.addView(arrow);

            content = new LinearLayout(ui);
            content.setOrientation(LinearLayout.VERTICAL);
            content.setPadding(outer ? pad / 2 : pad, 0, outer ? pad / 2 : pad, outer ? pad / 2 : pad);
            card.addView(content);
            Runnable draw = () -> {
                boolean open = store.getBoolean(key, false);
                content.setVisibility(open ? View.VISIBLE : View.GONE);
                arrow.setText(open ? "▾" : "▸");
                GradientDrawable background = new GradientDrawable();
                background.setCornerRadius(Theme.dp(ui, 14));
                background.setColor(outer ? Theme.accentSoft() : Theme.raised());
                background.setStroke(Theme.dp(ui, 1), open ? Theme.accent() : Theme.border());
                card.setBackground(background);
            };
            header.setOnClickListener(v -> {
                store.edit().putBoolean(key, content.getVisibility() != View.VISIBLE).apply();
                draw.run();
            });
            draw.run();
        }

        void update(String text) {
            if (!text.contentEquals(summary.getText())) summary.setText(text);
        }
    }

    void refresh() {
        int count = AutomationManager.activities().size();
        activities.update(count == 0 ? "Add activity" : count + (count == 1 ? " step" : " steps"));
        area.update(AutomationManagerPreferences.formatAutoAreaCatch(AutomationManager.savedAutoAreaCatchRadiusM())
            + "  /  " + AutomationManagerPreferences.formatAutoAreaSpin(AutomationManager.savedAutoAreaSpinRadiusM()));
        speed.update(AutomationManager.randomizeWalkSpeed()
            ? AutomationManager.walkSpeedRandomMinKmh() + "–" + AutomationManager.walkSpeedRandomMaxKmh() + " km/h"
            : AutomationManagerPreferences.formatWalkSpeed(AutomationManager.savedWalkSpeedKmh()));
        controls.update(AutomationManager.pauseDuringCooldown() ? "Pause on cooldown" : "No pause");
    }
}
