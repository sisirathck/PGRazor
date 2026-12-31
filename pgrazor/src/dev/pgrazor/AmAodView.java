package dev.pgrazor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.RippleDrawable;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.MotionEvent;
import android.view.WindowInsets;
import android.view.View;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextClock;
import java.util.Locale;

/** Extreme AOD. Android owns the minute and date updates, Pad owns the stats session. */
final class AmAodView extends FrameLayout {
    private final Runnable returnToStats, batteryChanged;

    private final android.view.Window coverWindow;

    AmAodView(Context context, android.view.Window coverWindow, Runnable returnToStats, Runnable minimize, Runnable batteryChanged) {
        super(context);
        this.coverWindow = coverWindow;
        this.returnToStats = returnToStats;
        this.batteryChanged = batteryChanged;
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        setClickable(true);
        setFocusableInTouchMode(true);
        setFitsSystemWindows(true);
        setAccessibilityPaneTitle("Extreme AOD");

        LinearLayout clock = new LinearLayout(context);
        clock.setOrientation(LinearLayout.VERTICAL);
        TextClock time = new TextClock(context);
        time.setFormat12Hour(pattern("hm"));
        time.setFormat24Hour(pattern("Hm"));
        time.setTypeface(Typeface.create("sans-serif-light", Typeface.NORMAL));
        time.setTextSize(54);
        time.setTextColor(0xffcccccc);
        time.setIncludeFontPadding(false);
        clock.addView(time);
        TextClock date = new TextClock(context);
        date.setFormat12Hour(pattern("EEE MMM d"));
        date.setFormat24Hour(date.getFormat12Hour());
        date.setTextSize(16);
        date.setTextColor(0xff999999);
        date.setPadding(Theme.dp(context, 3), Theme.dp(context, 4), 0, 0);
        clock.addView(date);
        LayoutParams group = new LayoutParams(-2, -2, Gravity.TOP | Gravity.START);
        group.setMarginStart(Theme.dp(context, 32));
        group.topMargin = Math.max(Theme.dp(context, 76), getResources().getDisplayMetrics().heightPixels / 5);
        addView(clock, group);
        addView(toolbar(context, returnToStats, null, null, minimize));
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        scheduleImmersive();
        batteryChanged.run();
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused) scheduleImmersive();
        batteryChanged.run();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) returnToStats.run();
        return true;
    }

    // A tap or a system overlay can reveal bars without changing window focus.
    // Run after Android dispatches the event, never during an insets traversal.
    private final Runnable restoreImmersive = this::restoreBars;

    private void restoreBars() {
        if (isAttachedToWindow() && isShown() && hasWindowFocus()
                && getContext() instanceof android.app.Activity) {
            Pad.protectAodBars(this);
            Pad.hideSystemBars(coverWindow);
        }
    }

    private void scheduleImmersive() {
        removeCallbacks(restoreImmersive);
        if (isAttachedToWindow() && hasWindowFocus()) postOnAnimation(restoreImmersive);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        boolean handled = super.dispatchTouchEvent(event);
        if (event.getActionMasked() == MotionEvent.ACTION_UP) scheduleImmersive();
        return handled;
    }

    @Override public WindowInsets onApplyWindowInsets(WindowInsets insets) {
        if (android.os.Build.VERSION.SDK_INT >= 30
                && (insets.isVisible(WindowInsets.Type.statusBars())
                    || insets.isVisible(WindowInsets.Type.navigationBars()))) {
            scheduleImmersive();
        }
        return super.onApplyWindowInsets(insets);
    }

    @Override public void onWindowSystemUiVisibilityChanged(int visible) {
        super.onWindowSystemUiVisibilityChanged(visible);
        int hidden = SYSTEM_UI_FLAG_FULLSCREEN | SYSTEM_UI_FLAG_HIDE_NAVIGATION;
        if (android.os.Build.VERSION.SDK_INT < 30 && (visible & hidden) != hidden)
            scheduleImmersive();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(restoreImmersive);
        super.onDetachedFromWindow();
    }

    private static String pattern(String skeleton) {
        return DateFormat.getBestDateTimePattern(Locale.getDefault(), skeleton);
    }

    static LinearLayout toolbar(Context context, Runnable left, Runnable manager, Runnable settings, Runnable minimize) {
        LinearLayout row = new LinearLayout(context);
        int inset = Theme.dp(context, 8);
        row.setPadding(inset, Theme.dp(context, 28), inset, 0);
        row.setLayoutParams(new LayoutParams(-1, -2, Gravity.TOP));
        row.setLayoutDirection(LAYOUT_DIRECTION_LTR);
        boolean extreme = manager == null;
        row.addView(new Action(context, extreme ? Icon.BACK : Icon.BATTERY, left));
        row.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        if (!extreme) {
            row.addView(new Action(context, Icon.MANAGER, manager));
            row.addView(new Action(context, Icon.SETTINGS, settings));
            row.addView(new View(context), new LinearLayout.LayoutParams(0, 1, 1));
        }
        row.addView(new Action(context, Icon.MINIMIZE, minimize));
        return row;
    }

    private enum Icon {
        BACK("Return to stats"), BATTERY("Extreme AOD"), MANAGER("Automation Manager settings"),
        SETTINGS("PGRazor settings"), MINIMIZE("Minimize");
        final String label;
        Icon(String label) { this.label = label; }
    }

    private static final class Action extends Button {
        private final Icon icon;
        private final Paint pen = new Paint(Paint.ANTI_ALIAS_FLAG);

        Action(Context context, Icon icon, Runnable action) {
            super(context);
            this.icon = icon;
            int size = Theme.dp(context, 48);
            setLayoutParams(new LinearLayout.LayoutParams(size, size));
            setContentDescription(icon.label);
            setTooltipText(icon.label);
            setOnClickListener(v -> action.run());
            setStateListAnimator(null);
            setBackground(new RippleDrawable(ColorStateList.valueOf(0x40ffffff), null,
                    SettingsUi.rounded(context, Color.WHITE, 24)));
            pen.setStyle(Paint.Style.STROKE);
            pen.setStrokeWidth(1.8f);
            pen.setStrokeCap(Paint.Cap.ROUND);
            pen.setColor(0xffaaaaaa);
        }

        @Override protected void onDraw(Canvas c) {
            c.save();
            c.translate(getWidth() / 2f, getHeight() / 2f);
            float scale = getWidth() / 48f;
            c.scale(scale, scale);
            switch (icon) {
                case BACK:
                    c.drawLine(-8, 0, 8, 0, pen);
                    c.drawLine(-8, 0, -1, -7, pen);
                    c.drawLine(-8, 0, -1, 7, pen);
                    break;
                case BATTERY:
                    c.drawRoundRect(-10, -6, 8, 6, 2, 2, pen);
                    c.drawLine(11, -2, 11, 2, pen);
                    c.drawLine(-4, 0, 2, 0, pen);
                    c.drawLine(-1, -3, -1, 3, pen);
                    break;
                case MANAGER:
                    for (int y = -6; y <= 6; y += 6) {
                        int x = y == 0 ? 4 : -4;
                        c.drawLine(-9, y, x - 2, y, pen);
                        c.drawCircle(x, y, 2, pen);
                        c.drawLine(x + 2, y, 9, y, pen);
                    }
                    break;
                case SETTINGS:
                    c.drawCircle(0, 0, 3, pen);
                    c.drawCircle(0, 0, 7, pen);
                    pen.setStrokeWidth(3);
                    for (int i = 0; i < 8; i++) {
                        c.drawLine(0, 7, 0, 9, pen);
                        c.rotate(45);
                    }
                    pen.setStrokeWidth(1.8f);
                    break;
                case MINIMIZE:
                    c.drawLine(-8, 4, 8, 4, pen);
                    break;
            }
            c.restore();
        }
    }
}
