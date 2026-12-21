package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.text.SpannableString;
import android.text.style.ForegroundColorSpan;
import android.text.style.RelativeSizeSpan;
import android.view.Gravity;
import android.view.View;
import android.widget.*;
import java.util.function.Consumer;
import java.util.function.IntConsumer;

/** The dashboard owns manager rules. Shortcuts open the app's existing shared editors. */
final class ManagerRules {
    static SharedPreferences layout(Context ui) {
        return ui.getSharedPreferences("am-layout-" + AccountProfiles.currentId(), Context.MODE_PRIVATE);
    }

    private final class Group {
        final String key, title;
        final Button header;
        final LinearLayout content;
        String summary = "";

        Group(LinearLayout parent, String key, String title) {
            this.key = key;
            this.title = title;
            header = new Button(ui);
            header.setAllCaps(false);
            header.setGravity(Gravity.CENTER_VERTICAL | Gravity.START);
            header.setMinHeight(Theme.dp(ui, 62));
            header.setSingleLine(false);
            parent.addView(header);
            content = new LinearLayout(ui);
            content.setOrientation(LinearLayout.VERTICAL);
            int pad = Theme.dp(ui, 10);
            content.setPadding(pad, pad, pad, pad);
            content.setVisibility(store.getBoolean(key, false) ? View.VISIBLE : View.GONE);
            parent.addView(content);
            header.setOnClickListener(v -> {
                boolean open = content.getVisibility() != View.VISIBLE;
                content.setVisibility(open ? View.VISIBLE : View.GONE);
                store.edit().putBoolean(key, open).apply();
                draw();
            });
        }

        void update(String value) {
            if (value.equals(summary)) return;
            summary = value;
            draw();
        }

        void draw() {
            String name = (content.getVisibility() == View.VISIBLE ? "▾   " : "▸   ") + title;
            SpannableString text = new SpannableString(name + "\n     " + summary);
            int start = name.length() + 1;
            text.setSpan(new ForegroundColorSpan(Theme.muted()), start, text.length(), 0);
            text.setSpan(new RelativeSizeSpan(.88f), start, text.length(), 0);
            header.setText(text);
        }
    }

    private final Context ui;
    private final SharedPreferences store;
    private final Group area, bag, gyms, boosts, tools;
    private final CheckBox catchOn, spinOn, scanner, egg, star;
    private final TextView gymStatus, stats;
    private AlertDialog dialog;

    ManagerRules(Activity activity, LinearLayout parent, IntConsumer page, Runnable items) {
        ui = parent.getContext();
        store = layout(ui);
        area = new Group(parent, "area", "Background & Area");
        bag = new Group(parent, "bag", "Bag, Balls & Cooldown");
        gyms = new Group(parent, "gyms", "Daily Caps & Gyms");
        boosts = new Group(parent, "boosts", "Breaks, Retries & Boosts");
        tools = new Group(parent, "tools", "Diagnostics & Quick Links");
        catchOn = toggle(area, "Background Catch", AutomationManager::setBackgroundCatch);
        spinOn = toggle(area, "Background Spin", AutomationManager::setBackgroundSpin);
        scanner = toggle(area, "Shiny Scanner · shared setting", ShinyScanner::setEnabled);
        note(area, "Scanning pauses Area Catch across every activity.");
        link(area, "Configure Shiny Scanner", () -> ShinyScanner.show(activity));
        link(bag, "Pokémon transfer rules", () -> navigate(page, 2));
        link(bag, "Item transfer rules", items);
        link(bag, "Ball selection & rolling limits", () -> SmartCatchSettings.show(activity));
        stats = note(gyms, "");
        link(gyms, "Autopilot catch & spin limits", () -> SmartCatchSettings.show(activity));
        link(gyms, "Auto Gym settings", () -> AutoGymDialog.show(activity));
        link(gyms, "Gym Slotter & Berry Feeder", () -> GymAutomationSettings.show(activity));
        note(boosts, "Shared automatic boosts also apply outside the plan.");
        egg = toggle(boosts, "Auto Lucky Egg", Control::setAutoLuckyEgg);
        star = toggle(boosts, "Auto Star Piece", Control::setAutoStarPiece);
        link(tools, "Run log & export", () -> LogActivity.open(activity));
        gymStatus = note(tools, "");
        link(tools, "Catch & Collect", () -> navigate(page, 1));
        link(tools, "Smart Catch", () -> SmartCatchSettings.show(activity));
        link(tools, "Autopilot", () -> navigate(page, 3));
        link(tools, "Battles", () -> navigate(page, 4));
        link(tools, "Gifts", () -> GiftBatchDialog.show(activity));
        link(tools, "EZ Button Dailies", () -> EzDailiesDialog.show(activity));
    }

    LinearLayout area() { return area.content; }
    LinearLayout bag() { return bag.content; }
    LinearLayout tools() { return tools.content; }
    void bind(AlertDialog owner) { dialog = owner; }

    private void navigate(IntConsumer page, int index) {
        dialog.dismiss();
        page.accept(index);
    }

    private CheckBox toggle(Group group, String title, Consumer<Boolean> listener) {
        CheckBox box = new CheckBox(ui);
        box.setText(title);
        box.setOnClickListener(v -> { listener.accept(box.isChecked()); refresh(); });
        group.content.addView(box);
        return box;
    }

    private TextView note(Group group, String text) {
        TextView view = new TextView(ui);
        view.setText(text);
        group.content.addView(view);
        return view;
    }

    private void link(Group group, String title, Runnable open) {
        Button button = new Button(ui);
        button.setText(title + "   ›");
        button.setAllCaps(false);
        button.setOnClickListener(v -> open.run());
        group.content.addView(button);
    }

    private static String on(boolean value) { return value ? "on" : "off"; }

    void refresh() {
        catchOn.setChecked(AutomationManager.backgroundCatch());
        spinOn.setChecked(AutomationManager.backgroundSpin());
        scanner.setChecked(ShinyScanner.enabled());
        egg.setChecked(Control.autoLuckyEgg());
        star.setChecked(Control.autoStarPiece());
        String c = catchOn.isChecked() ? AutomationManagerPreferences.formatAutoAreaCatch(AutomationManager.savedAutoAreaCatchRadiusM()) : "off";
        String s = spinOn.isChecked() ? AutomationManagerPreferences.formatAutoAreaSpin(AutomationManager.savedAutoAreaSpinRadiusM()) : "off";
        area.update("Catch " + c + " · Spin " + s + " · Shiny " + on(scanner.isChecked()) + " · " + AutomationManager.savedWalkSpeedKmh() + " km/h");
        bag.update("Transfer " + on(Control.autoTransferEnabled()) + " · Cooldown pause " + on(AutomationManager.pauseDuringCooldown()));
        AutoGymPreferences gym = AutoGym.preferences();
        gyms.update("Deploy " + on(gym.deploy) + " · " + (gym.maxGyms == 0 ? "No session cap" : gym.maxGyms + " gyms per session"));
        if (gyms.content.getVisibility() == View.VISIBLE) {
            SessionStatsHistory.Change day = SessionStats.change(SessionStatsHistory.DAY_MS);
            stats.setText(day == null ? "Waiting for session statistics" : "Last 24 h · " + Math.round(day.get(SessionStatsHistory.CAUGHT))
                + " catches · " + Math.round(day.get(SessionStatsHistory.STOPS)) + " stops"
                + (day.coveredMs < SessionStatsHistory.DAY_MS ? " (partial history)" : ""));
        }
        boosts.update("Lucky Egg " + on(egg.isChecked()) + " · Star Piece " + on(star.isChecked()));
        tools.update("Run log · Gym status · Tools");
        if (tools.content.getVisibility() == View.VISIBLE)
            gymStatus.setText("Auto Gym · " + AutoGym.status() + "\nGym Slotter · " + GymAutomationSettings.status());
    }
}
