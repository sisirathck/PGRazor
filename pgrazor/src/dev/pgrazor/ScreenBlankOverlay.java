package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.app.Dialog;
import android.graphics.Color;
import android.os.Build;
import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowInsets;
import android.view.WindowInsetsController;
import android.view.WindowManager;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.util.Date;
import java.util.Locale;
import org.json.JSONObject;

/** The AMOLED dashboard stays above the game while the normal Pad heartbeat drives automation. */
final class ScreenBlankOverlay {
    private final Activity activity;
    private final Runnable openSettings;
    private final LocalTimeClock locationClock = new LocalTimeClock();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final Runnable update = this::refresh;
    private Dialog dialog;
    private int mode;
    private long started, nextInventory;
    private LinearLayout body;
    private TextView clock, action, lanes, stats, gym, catchNotice, shiny;
    private android.widget.ProgressBar xp;
    private Button history, stop;
    private final Button[] boosts = new Button[4];
    private PowerMapView map;
    private BattlePanel battle;
    private JSONObject names;

    ScreenBlankOverlay(Activity activity, Runnable openSettings) {
        this.activity = activity;
        this.openSettings = openSettings;
    }

    void sync() {
        int requested = Control.powerMode();
        if (requested == mode) return;
        if (requested == 0 || activity.isFinishing() || activity.isDestroyed()) {
            close();
            return;
        }
        if (mode == 0) {
            started = System.currentTimeMillis();
            Control.aodCatches.reset();
            Control.aodBoosts.reset();
            nextInventory = 0;
            names = PokemonSpeciesDialog.readNames(activity);
            dialog = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
            dialog.setOnDismissListener(d -> close());
            dialog.setCanceledOnTouchOutside(false);
        }
        mode = requested;
        build();
        if (!dialog.isShowing()) dialog.show();
        Window window = dialog.getWindow();
        if (window != null) {
            window.setLayout(-1, -1);
            window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            View decor = window.getDecorView();
            if (Build.VERSION.SDK_INT >= 30) {
                WindowInsetsController controller = decor.getWindowInsetsController();
                if (controller != null) {
                    controller.hide(WindowInsets.Type.systemBars());
                    controller.setSystemBarsBehavior(WindowInsetsController.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE);
                }
            } else decor.setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN
                | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY);
        }
        refresh();
    }

    private void build() {
        LinearLayout root = new LinearLayout(activity);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setBackgroundColor(Color.BLACK);
        root.setPadding(dp(12), dp(6), dp(12), dp(6));
        LinearLayout controls = new LinearLayout(activity);
        controls.setGravity(Gravity.END);
        root.addView(controls);
        button(controls, mode == 2 ? "Minimal" : "2D map", () -> {
            Control.setPowerMode(mode == 2 ? 1 : 2);
            sync();
        });
        button(controls, "Settings", () -> {
            close();
            openSettings.run();
        });
        button(controls, "Game", this::close);
        map = null;
        battle = null;
        if (mode == 2) {
            map = new PowerMapView(activity);
            android.widget.FrameLayout stage = new android.widget.FrameLayout(activity);
            stage.addView(map, new android.widget.FrameLayout.LayoutParams(-1, -1));
            battle = new BattlePanel(activity, map);
            stage.addView(battle, new android.widget.FrameLayout.LayoutParams(-1, -1));
            root.addView(stage, new LinearLayout.LayoutParams(-1, 0, 1));
        }

        ScrollView scroll = new ScrollView(activity);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, mode == 2 ? 1.25f : 1f));
        body = new LinearLayout(activity);
        body.setOrientation(LinearLayout.VERTICAL);
        scroll.addView(body);
        clock = label(23, 0xffeef6fa);
        clock.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        clock.setFontFeatureSettings("tnum");
        action = label(16, 0xff6de4cb);
        lanes = label(13, 0xffbac8d2);
        section("Session");
        stats = label(14, 0xffbac8d2);
        xp = new android.widget.ProgressBar(activity, null, android.R.attr.progressBarStyleHorizontal);
        xp.setMax(1000);
        xp.setContentDescription("Trainer level progress");
        body.addView(xp, new LinearLayout.LayoutParams(-1, dp(5)));
        xp.setProgressTintList(android.content.res.ColorStateList.valueOf(0xff6de4cb));
        section("Gyms & PokéCoins");
        gym = label(14, 0xfff1d298);
        catchNotice = label(14, 0xff6de4cb);
        shiny = label(14, 0xff6de4cb);
        section("Boosts");
        LinearLayout pair = null;
        for (int i = 0; i < boosts.length; i++) {
            if (i % 2 == 0) {
                pair = new LinearLayout(activity);
                body.addView(pair);
            }
            final int boost = i;
            boosts[i] = button(pair, AodBoosts.NAMES[i], () -> {
                if (Control.aodBoosts.request(boost, SystemClock.elapsedRealtime())) refresh();
            });
            boosts[i].setMinHeight(dp(72));
        }
        LinearLayout actions = new LinearLayout(activity);
        body.addView(actions);
        history = button(actions, "Catch history", this::showHistory);
        stop = button(actions, "Stop AM", () -> {
            AutomationManager.setActive(false);
            refresh();
        });
        dialog.setContentView(root);
    }

    private void refresh() {
        handler.removeCallbacks(update);
        if (dialog == null || !dialog.isShowing()) return;
        long now = System.currentTimeMillis();
        long elapsed = SystemClock.elapsedRealtime();
        AutoGym.requestToday();
        if (elapsed >= nextInventory) {
            Control.requestItemCatalog();
            nextInventory = elapsed + 30_000L;
        }
        String local = locationClock.label(Control.currentLatitude(), Control.currentLongitude(), now,
            DateFormat.is24HourFormat(activity), Locale.getDefault());
        set(clock, DateFormat.getTimeFormat(activity).format(new Date(now)) + "  ·  " + local);
        boolean managed = AutomationManager.active();
        String live = managed ? AutomationManager.liveAction() : Control.vgpStatus();
        set(action, live + (managed && !AutomationManager.nextActivityTitle().isEmpty()
            ? "\nNext · " + AutomationManager.nextActivityTitle() : ""));
        int runningLanes = Control.vgpRunningLanes();
        set(lanes, "Catch " + ((runningLanes & 1) != 0 ? "on" : "idle") + "  ·  Spin "
            + ((runningLanes & 2) != 0 ? "on" : "idle") + "  ·  Cooldown " + Cooldown.label());
        stop.setVisibility(managed ? View.VISIBLE : View.GONE);
        SessionStatsHistory.Change change = SessionStats.change(Math.max(1, now - started));
        String session = change == null ? "Waiting for session stats" : String.format(Locale.US,
            "+%,.0f XP · +%,.0f Stardust\n%,.0f caught · %,.0f stops · %.2f km",
            change.get(SessionStatsHistory.XP), change.get(SessionStatsHistory.DUST),
            change.get(SessionStatsHistory.CAUGHT), change.get(SessionStatsHistory.STOPS),
            change.get(SessionStatsHistory.KM));
        int total = Control.itemBagTotal(), capacity = Control.itemBagMax();
        if (total >= 0 && capacity > 0) session += "\nItem bag · " + total + "/" + capacity;
        TrainerXpProgress level = SessionStats.trainerProgress();
        xp.setVisibility(level == null ? View.GONE : View.VISIBLE);
        if (level != null) {
            session += "\nLevel " + level.level + (level.max ? " · Max level" :
                String.format(Locale.US, " · %,d / %,d XP", level.current, level.required));
            xp.setProgress(Math.round(level.fraction() * 1000));
        }
        int balls = Control.berryCount(1), great = Control.berryCount(2), ultra = Control.berryCount(3);
        if (balls + great + ultra > 0) session += "\nBalls · " + balls + " Poké · " + great + " Great · " + ultra + " Ultra";
        set(stats, session);
        DefenderGoal.Display defenders = AutoGym.defenderDisplay();
        StringBuilder line = new StringBuilder(defenders.count < 0 ? "Defenders · waiting for Today"
            : "Defenders · " + defenders.count);
        if (defenders.earned >= 0) line.append("  ·  ").append(defenders.earned).append("/50 PokéCoins today");
        if (defenders.total > defenders.earned) line.append("  ·  ").append(defenders.total).append("/50 projected");
        for (int i = 0; i < defenders.durations.length; i++) {
            int dex = defenders.species[i];
            line.append("\n").append(dex > 0 ? name(dex) : "Defender " + (i + 1))
                .append("  ·  ").append(defenders.durations[i]);
        }
        set(gym, line.toString());
        AodCatches.Notice notice = Control.aodCatches.current(elapsed);
        catchNotice.setVisibility(notice == null ? View.GONE : View.VISIBLE);
        set(catchNotice, notice == null ? "" : notice.label(names));
        history.setEnabled(Control.aodCatches.size() > 0);
        boolean scanner = ShinyScanner.enabled();
        boolean sniper = ShundoSniper.active();
        shiny.setVisibility(scanner || sniper ? View.VISIBLE : View.GONE);
        if (scanner || sniper) set(shiny, scanner ? "Shiny Scanner · " + ShinyScanner.status()
            : "Shiny Sniper · " + ShundoSniper.statusText());
        for (int i = 0; i < boosts.length; i++) {
            String timer = Control.aodBoosts.timer(i, elapsed);
            set(boosts[i], Control.aodBoosts.name(i, elapsed) + "\n"
                + (timer.isEmpty() || "—".equals(timer) ? Control.aodBoosts.status(i, elapsed) : timer));
            boosts[i].setEnabled(Control.aodBoosts.available(i, elapsed));
        }
        if (map != null) {
            BattleFeed.Frame frame = Control.aodBattles.frame(elapsed);
            battle.setVisibility(frame == null ? View.GONE : View.VISIBLE);
            if (frame == null) map.refresh();
            else battle.render(frame);
        }
        // Offset the text gradually on OLED screens without moving touch targets.
        float shift = dp(2) * ((elapsed / 60_000L) % 3 - 1);
        body.setTranslationX(shift);
        handler.postDelayed(update, 1000);
    }

    private void showHistory() { showHistory(false); }

    private void showHistory(boolean shinyOnly) {
        AodCatches.Notice[] catches = Control.aodCatches.recent(shinyOnly, 100);
        String[] rows = new String[catches.length];
        for (int i = 0; i < rows.length; i++) rows[i] = catches[i].label(names) + " · " + catches[i].status();
        AlertDialog.Builder prompt = new AlertDialog.Builder(activity)
            .setTitle(shinyOnly ? "Recent shiny catches" : "Recent catches")
            .setPositiveButton("Close", null)
            .setNeutralButton(shinyOnly ? "All catches" : "Shiny only", (d, i) -> showHistory(!shinyOnly));
        if (rows.length == 0) prompt.setMessage("No catches to show.");
        else prompt.setItems(rows, (d, i) -> {});
        prompt.show();
    }

    void close() {
        handler.removeCallbacks(update);
        Control.setPowerMode(0);
        mode = 0;
        Dialog old = dialog;
        dialog = null;
        if (old != null) {
            old.setOnDismissListener(null);
            old.dismiss();
        }
    }

    private String name(int dex) {
        return names == null ? "#" + dex : names.optString(Integer.toString(dex), "#" + dex);
    }
    private TextView label(int size, int color) {
        TextView view = new TextView(activity);
        view.setTextSize(size);
        view.setLineSpacing(dp(2), 1f);
        view.setTextColor(color);
        view.setPadding(dp(4), dp(5), dp(4), dp(5));
        body.addView(view);
        return view;
    }
    private void section(String title) {
        TextView caption = label(12, 0xff93a9bf);
        caption.setText(title.toUpperCase(Locale.ROOT));
        caption.setLetterSpacing(0.12f);
        caption.setTypeface(android.graphics.Typeface.DEFAULT_BOLD);
        caption.setPadding(dp(4), dp(14), dp(4), dp(4));
    }
    private Button button(LinearLayout row, String title, Runnable click) {
        Button b = new Button(activity);
        b.setText(title);
        b.setAllCaps(false);
        b.setOnClickListener(v -> click.run());
        b.setTextSize(14);
        b.setMinHeight(dp(48));
        b.setPadding(dp(5), dp(7), dp(5), dp(7));
        boolean danger = "Stop AM".equals(title);
        android.graphics.drawable.GradientDrawable tile = new android.graphics.drawable.GradientDrawable();
        tile.setCornerRadius(dp(15));
        tile.setColor(danger ? 0xff30171e : 0xff101b22);
        tile.setStroke(dp(1), danger ? 0xff643042 : 0xff253740);
        b.setBackgroundTintList(null);
        b.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x445fe1ce), tile, null));
        b.setTextColor(new android.content.res.ColorStateList(
            new int[][]{{android.R.attr.state_enabled}, {}},
            new int[]{danger ? 0xffffabb6 : 0xff89ebdb, 0xffa5b6c3}));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1);
        params.setMargins(dp(3), dp(3), dp(3), dp(3));
        row.addView(b, params);
        return b;
    }
    private static void set(TextView view, String text) {
        if (!text.contentEquals(view.getText())) view.setText(text);
    }
    private int dp(int value) {
        return Math.round(value * activity.getResources().getDisplayMetrics().density);
    }
}
