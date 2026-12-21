package dev.pgrazor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.drawable.ColorDrawable;
import android.view.MotionEvent;
import android.view.View;
import android.widget.FrameLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/** One track with two independently focusable native thumbs. */
final class WalkSpeedRange extends FrameLayout {
    private static final int MAX = AutomationManagerPreferences.WALK_SPEED_MAX_KMH;
    private final Paint track = new Paint(Paint.ANTI_ALIAS_FLAG);
    private final int inset;
    private final TextView label;
    private final SeekBar low, high;
    private SeekBar dragging;

    WalkSpeedRange(Context ui, TextView label) {
        super(ui);
        this.label = label;
        inset = Theme.dp(ui, 18);
        low = thumb("Minimum random walk speed in km/h");
        high = thumb("Maximum random walk speed in km/h");
        setWillNotDraw(false);
        track.setStrokeCap(Paint.Cap.ROUND);
    }

    private SeekBar thumb(String name) {
        SeekBar bar = new SeekBar(getContext());
        bar.setMax(MAX);
        bar.setContentDescription(name);
        bar.setProgressDrawable(new ColorDrawable(0));
        bar.setThumbTintList(ColorStateList.valueOf(Theme.accent()));
        bar.setPadding(inset, 0, inset, 0);
        addView(bar, new LayoutParams(-1, Theme.dp(getContext(), 48)));
        bar.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            public void onProgressChanged(SeekBar source, int value, boolean user) {
                if (!user) return;
                if (source == low) {
                    AutomationManager.setWalkSpeedRandomMinKmh(Math.min(value, high.getProgress()));
                } else {
                    AutomationManager.setWalkSpeedRandomMaxKmh(Math.max(value, low.getProgress()));
                }
                refresh(AutomationManager.walkSpeedRandomMinKmh(), AutomationManager.walkSpeedRandomMaxKmh());
            }
            public void onStartTrackingTouch(SeekBar source) {}
            public void onStopTrackingTouch(SeekBar source) {}
        });
        return bar;
    }

    void refresh(int min, int max) {
        low.setProgress(min);
        high.setProgress(max);
        String text = "Random speed  ·  " + min + "–" + max + " km/h";
        if (!text.contentEquals(label.getText())) {
            label.setText(text);
            invalidate();
        }
    }

    private float x(int speed) {
        float part = (float) speed / MAX;
        if (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) part = 1 - part;
        return inset + part * (getWidth() - 2 * inset);
    }

    @Override protected void onDraw(Canvas canvas) {
        super.onDraw(canvas);
        float y = getHeight() / 2f;
        track.setColor(Theme.muted());
        track.setAlpha(105);
        track.setStrokeWidth(Theme.dp(getContext(), 2));
        canvas.drawLine(x(0), y, x(MAX), y, track);
        track.setColor(Theme.accent());
        track.setStrokeWidth(Theme.dp(getContext(), 4));
        canvas.drawLine(x(low.getProgress()), y, x(high.getProgress()), y, track);
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        int action = event.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            dragging = null;
            getParent().requestDisallowInterceptTouchEvent(true);
        }
        if (dragging == null && action != MotionEvent.ACTION_CANCEL) {
            float middle = (x(low.getProgress()) + x(high.getProgress())) / 2f;
            // When the handles coincide, wait for a direction before choosing one.
            if (low.getProgress() == high.getProgress() && Math.abs(event.getX() - middle) < 1) return true;
            boolean left = event.getX() < middle;
            dragging = left != (getLayoutDirection() == View.LAYOUT_DIRECTION_RTL) ? low : high;
            if (action != MotionEvent.ACTION_DOWN) {
                MotionEvent down = MotionEvent.obtain(event);
                down.setAction(MotionEvent.ACTION_DOWN);
                dragging.dispatchTouchEvent(down);
                down.recycle();
            }
        }
        if (dragging != null) dragging.dispatchTouchEvent(event);
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) dragging = null;
        return true;
    }
}
