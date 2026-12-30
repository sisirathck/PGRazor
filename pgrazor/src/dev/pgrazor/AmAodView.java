package dev.pgrazor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextClock;
import android.widget.TextView;
import android.widget.ToggleButton;
import java.text.NumberFormat;
import java.util.Locale;

/** Minimal clock in the game window, sharing the AMOLED stats session owned by Pad. */
final class AmAodView extends FrameLayout {
    private static final int INK = 0xffcccccc;
    private static final int MUTED = 0xff999999;
    private static final int GREEN = 0xff83d8a4;
    private final TextView trainerLevel, automation;
    private final ToggleButton battery;
    private final Runnable returnToStats, batteryChanged;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final Runnable tick = this::refresh;
    private int shownLevel = -1;
    private int shownAutomation = -1;

    AmAodView(Context context, Runnable amSettings, Runnable razorSettings, Runnable batteryChanged,
              Runnable returnToGame, Runnable returnToStats) {
        super(context);
        this.returnToStats = returnToStats;
        this.batteryChanged = batteryChanged;
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        setClickable(true);
        setFocusableInTouchMode(true);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("Always-on display");

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setGravity(Gravity.CENTER);
        content.setPadding(dp(12), dp(16), dp(12), dp(16));
        scroll.addView(content);

        TextClock time = new TextClock(context);
        time.setFormat12Hour(pattern("hm"));
        time.setFormat24Hour(pattern("Hm"));
        time.setTypeface(Theme.mono());
        addText(content, time, 44, INK, 0);

        TextClock date = new TextClock(context);
        String dateFormat = pattern("EEE MMM d");
        date.setFormat12Hour(dateFormat);
        date.setFormat24Hour(dateFormat);
        addText(content, date, 16, MUTED, 2);

        trainerLevel = new TextView(context);
        addText(content, trainerLevel, 16, INK, 12);
        automation = new TextView(context);
        addText(content, automation, 12, MUTED, 8);

        LinearLayout settings = addRow(content, 20);
        Button manager = button(context, "AM settings", amSettings);
        manager.setContentDescription("Automation Manager settings");
        addAction(settings, manager);
        addAction(settings, button(context, "PGRazor settings", razorSettings));
        battery = new BatteryButton(context);
        battery.setOnCheckedChangeListener((view, checked) -> {
            view.invalidate();
            batteryChanged.run();
        });
        LinearLayout.LayoutParams batteryLayout = new LinearLayout.LayoutParams(dp(48), dp(48));
        batteryLayout.setMarginStart(dp(4));
        settings.addView(battery, batteryLayout);

        LinearLayout navigation = addRow(content, 8);
        addAction(navigation, button(context, "Return to game", returnToGame));
        addAction(navigation, button(context, "Return to stats", returnToStats));
    }

    boolean extremeBattery() { return battery.isChecked(); }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        // The settings and pocket-mode dialogs cover the clock in their own windows.
        batteryChanged.run();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) returnToStats.run();
        return true;
    }

    private void refresh() {
        int level = AccountProfiles.verifiedTrainerLevel();
        if (level != shownLevel) {
            shownLevel = level;
            trainerLevel.setText(level > 0 ? "Trainer level " + numbers.format(level) : "Trainer level unavailable");
        }
        boolean running = AutomationManager.active() || AutomationManagerMultiAccount.running();
        int state = AutomationManager.paused() ? 2 : running ? 1 : 0;
        if (state != shownAutomation) {
            shownAutomation = state;
            automation.setText(state == 2 ? "Automation paused" : state == 1 ? "Automation running" : "Automation stopped");
            automation.setTextColor(state == 2 ? 0xffe3b16a : state == 1 ? GREEN : MUTED);
        }
        postDelayed(tick, 1000);
    }

    private static String pattern(String skeleton) {
        return DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton);
    }

    private int dp(int value) { return SettingsUi.dp(getContext(), value); }

    private void addText(LinearLayout content, TextView view, int size, int color, int gap) {
        view.setGravity(Gravity.CENTER);
        view.setTextSize(size);
        view.setTextColor(color);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        layout.topMargin = dp(gap);
        content.addView(view, layout);
    }

    private LinearLayout addRow(LinearLayout content, int gap) {
        LinearLayout row = new LinearLayout(getContext());
        row.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        layout.topMargin = dp(gap);
        content.addView(row, layout);
        return row;
    }

    private void addAction(LinearLayout row, Button button) {
        LinearLayout.LayoutParams layout = new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f);
        layout.setMarginStart(dp(4));
        layout.setMarginEnd(dp(4));
        row.addView(button, layout);
    }

    static Button button(Context context, String label, Runnable action) {
        Button button = new Button(context);
        styleButton(button);
        int padding = SettingsUi.dp(context, 6);
        button.setPadding(padding, padding, padding, padding);
        button.setText(label);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private static void styleButton(Button button) {
        Context context = button.getContext();
        int target = SettingsUi.dp(context, 48);
        button.setMinWidth(target);
        button.setMinHeight(target);
        button.setAllCaps(false);
        button.setTextSize(13);
        button.setTextColor(INK);
        button.setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff),
                SettingsUi.rounded(context, 0xff171717, 12), null));
        button.setStateListAnimator(null);
    }

    private static final class BatteryButton extends ToggleButton {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path bolt = new Path();

        BatteryButton(Context context) {
            super(context);
            styleButton(this);
            setTextOn("");
            setTextOff("");
            setText("");
            setContentDescription("Extreme battery mode");
            if (Build.VERSION.SDK_INT >= 26) setTooltipText("Extreme battery mode");
            bolt.moveTo(13, 7);
            bolt.lineTo(9, 12);
            bolt.lineTo(12, 12);
            bolt.lineTo(11, 17);
            bolt.lineTo(16, 11);
            bolt.lineTo(13, 11);
            bolt.close();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = SettingsUi.dp(getContext(), 24);
            canvas.save();
            canvas.translate((getWidth() - size) / 2, (getHeight() - size) / 2);
            canvas.scale(size / 24, size / 24);
            paint.setColor(isChecked() ? GREEN : INK);
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(1.5f);
            canvas.drawRoundRect(2, 6, 20, 18, 2, 2, paint);
            paint.setStyle(Paint.Style.FILL);
            canvas.drawRect(21, 9, 23, 15, paint);
            if (isChecked()) canvas.drawPath(bolt, paint);
            canvas.restore();
        }
    }
}
