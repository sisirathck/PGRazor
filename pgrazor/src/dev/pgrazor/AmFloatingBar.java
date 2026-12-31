package dev.pgrazor;

import android.app.Activity;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

/**
 * Compact, expandable floating Automation Manager bar placed beside the Razor launcher on the
 * home display, modeled after the dev branch design with Play/Pause/Stop controls, live status,
 * and a shortcut to Automation Manager settings.
 */
final class AmFloatingBar extends LinearLayout {
    private static final int GLYPH_PLAY = 1;
    private static final int GLYPH_PAUSE = 2;
    private static final int GLYPH_STOP = 3;
    private static final int GLYPH_SETTINGS = 4;
    private static final int GLYPH_EXPAND = 5;
    private static final int GLYPH_COLLAPSE = 6;
    private static final int GLYPH_STATS = 7;

    private final Activity activity;
    private final Runnable onRefresh;
    private View.OnTouchListener dragListener;

    private final LinearLayout compactRow;
    private final GlyphButton compactPlayBtn;
    private final GlyphButton compactStopBtn;
    private final View compactDot;
    private final TextView compactText;
    private final GlyphButton compactStatsBtn;
    private final GlyphButton compactExpandBtn;

    private final LinearLayout expandedBox;
    private final GlyphButton playPauseBtn;
    private final GlyphButton stopBtn;
    private final GlyphButton settingsBtn;
    private final GlyphButton statsBtn;
    private final View statusDot;
    private final TextView headerTitle;
    private final TextView statusDetail;
    private final GlyphButton collapseBtn;

    private boolean expanded;
    private boolean layoutInitialized;
    private int appliedLook = -1;

    AmFloatingBar(Activity activity, Runnable onRefresh, Runnable onOpenStats) {
        super(activity);
        this.activity = activity;
        this.onRefresh = onRefresh;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(dp(8));

        // ── Compact pill ──
        compactRow = new LinearLayout(activity);
        compactRow.setOrientation(HORIZONTAL);
        compactRow.setGravity(Gravity.CENTER_VERTICAL);
        compactRow.setPadding(dp(6), dp(4), dp(6), dp(4));

        compactPlayBtn = new GlyphButton(activity, GLYPH_PLAY, 28, "Start Automation Manager");
        compactPlayBtn.setOnClickListener(v -> onPlayOrPause());
        compactRow.addView(compactPlayBtn, lp(dp(30), dp(30), 0, 0, dp(4), 0));

        compactStopBtn = new GlyphButton(activity, GLYPH_STOP, 28, "Stop Automation Manager");
        compactStopBtn.setOnClickListener(v -> onStop());
        compactRow.addView(compactStopBtn, lp(dp(30), dp(30), 0, 0, dp(6), 0));

        compactDot = new View(activity);
        compactRow.addView(compactDot, lp(dp(8), dp(8), 0, 0, dp(6), 0));

        compactText = new TextView(activity);
        compactText.setTextSize(11);
        compactText.setTypeface(Theme.medium());
        compactText.setSingleLine(true);
        compactText.setEllipsize(TextUtils.TruncateAt.END);
        compactText.setMaxWidth(dp(120));
        compactText.setPadding(0, 0, dp(6), 0);
        compactText.setOnClickListener(v -> toggleExpanded());
        compactRow.addView(compactText, new LayoutParams(0, -2, 1f));

        compactStatsBtn = new GlyphButton(activity, GLYPH_STATS, 28, "Open AMOLED stats");
        compactStatsBtn.setOnClickListener(v -> onOpenStats.run());
        compactRow.addView(compactStatsBtn, lp(dp(30), dp(30), 0, 0, dp(4), 0));

        compactExpandBtn = new GlyphButton(activity, GLYPH_EXPAND, 24, "Expand Automation Manager bar");
        compactExpandBtn.setOnClickListener(v -> toggleExpanded());
        compactRow.addView(compactExpandBtn, lp(dp(26), dp(26), 0, 0, 0, 0));
        addView(compactRow, new LayoutParams(-2, -2));

        // ── Expanded card ──
        expandedBox = new LinearLayout(activity);
        expandedBox.setOrientation(VERTICAL);
        expandedBox.setPadding(dp(8), dp(6), dp(8), dp(6));

        LinearLayout header = new LinearLayout(activity);
        header.setOrientation(HORIZONTAL);
        header.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = new View(activity);
        header.addView(statusDot, lp(dp(8), dp(8), 0, 0, dp(6), 0));

        headerTitle = new TextView(activity);
        headerTitle.setTextSize(12);
        headerTitle.setTypeface(Theme.medium());
        headerTitle.setSingleLine(true);
        headerTitle.setText("Automation Manager");
        header.addView(headerTitle, new LayoutParams(0, -2, 1f));

        collapseBtn = new GlyphButton(activity, GLYPH_COLLAPSE, 24, "Collapse Automation Manager bar");
        collapseBtn.setOnClickListener(v -> toggleExpanded());
        header.addView(collapseBtn, lp(dp(26), dp(26), dp(6), 0, 0, 0));
        expandedBox.addView(header, new LayoutParams(-1, -2));

        statusDetail = new TextView(activity);
        statusDetail.setTextSize(11);
        statusDetail.setTypeface(Theme.mono());
        statusDetail.setSingleLine(true);
        statusDetail.setEllipsize(TextUtils.TruncateAt.END);
        statusDetail.setPadding(0, dp(3), 0, dp(6));
        expandedBox.addView(statusDetail, new LayoutParams(-1, -2));

        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(HORIZONTAL);
        controls.setGravity(Gravity.CENTER_VERTICAL);

        playPauseBtn = new GlyphButton(activity, GLYPH_PLAY, 32, "Start Automation Manager");
        playPauseBtn.setOnClickListener(v -> onPlayOrPause());
        controls.addView(playPauseBtn, lp(dp(36), dp(32), 0, 0, dp(6), 0));

        stopBtn = new GlyphButton(activity, GLYPH_STOP, 32, "Stop Automation Manager");
        stopBtn.setOnClickListener(v -> onStop());
        controls.addView(stopBtn, lp(dp(36), dp(32), 0, 0, dp(6), 0));

        settingsBtn = new GlyphButton(activity, GLYPH_SETTINGS, 32, "Open Automation Manager settings");
        settingsBtn.setOnClickListener(v -> AutomationManagerDialog.show(activity));
        controls.addView(settingsBtn, lp(dp(36), dp(32), 0, 0, dp(6), 0));
        statsBtn = new GlyphButton(activity, GLYPH_STATS, 32, "Open AMOLED stats");
        statsBtn.setOnClickListener(v -> onOpenStats.run());
        controls.addView(statsBtn, lp(dp(36), dp(32), 0, 0, 0, 0));
        expandedBox.addView(controls, new LayoutParams(-2, -2));

        expandedBox.setVisibility(View.GONE);
        addView(expandedBox, new LayoutParams(dp(210), -2));
        applyTheme();
    }

    void setDragListener(View.OnTouchListener listener) {
        dragListener = listener;
        compactRow.setOnTouchListener(listener);
        compactText.setOnTouchListener(listener);
        headerTitle.setOnTouchListener(listener);
        expandedBox.setOnTouchListener(listener);
    }

    private void toggleExpanded() {
        expanded = !expanded;
        if (layoutInitialized) {
            try { TransitionManager.beginDelayedTransition(this); } catch (Throwable ignored) {}
        }
        compactRow.setVisibility(expanded ? View.GONE : View.VISIBLE);
        expandedBox.setVisibility(expanded ? View.VISIBLE : View.GONE);
        refresh();
    }

    private void onPlayOrPause() {
        boolean running = AutomationManager.active() || AutomationManagerMultiAccount.running();
        if (!running) {
            String error = Control.startAutomationManager();
            if (error != null) Toast.makeText(activity, error, Toast.LENGTH_SHORT).show();
        } else if (AutomationManager.active() && AutomationManager.paused()) {
            String error = Control.resumeAutomationManager();
            if (error != null) Toast.makeText(activity, error, Toast.LENGTH_LONG).show();
        } else if (AutomationManager.active()) {
            Control.pauseAutomationManager();
        }
        refresh();
        if (onRefresh != null) onRefresh.run();
    }

    private void onStop() {
        if (!AutomationManager.active() && !AutomationManagerMultiAccount.running()) return;
        Control.stopAutomationManager();
        refresh();
        if (onRefresh != null) onRefresh.run();
    }

    void applyTheme() {
        boolean dark = Theme.dark();
        int look = dark ? 1 : 0;
        if (look == appliedLook) return;
        appliedLook = look;

        // The parent widget draws the shared card around the launcher and controls.
        setBackground(null);

        int ink = dark ? 0xffeef2f7 : 0xff111827;
        int dim = dark ? 0xff9aa6b8 : 0xff4b5563;
        compactText.setTextColor(ink);
        headerTitle.setTextColor(ink);
        statusDetail.setTextColor(dim);
        compactExpandBtn.setColors(0x00000000, dim);
        collapseBtn.setColors(0x00000000, dim);
        int actionFill = dark ? 0x33475569 : 0x1a1f2937;
        settingsBtn.setColors(actionFill, ink);
        compactStatsBtn.setColors(actionFill, ink);
        statsBtn.setColors(actionFill, ink);
    }

    void refresh() {
        layoutInitialized = true;
        applyTheme();
        boolean dark = Theme.dark();
        boolean active = AutomationManager.active() || AutomationManagerMultiAccount.running();
        boolean paused = AutomationManager.paused();

        int dotColor = active ? (paused ? 0xfff59e0b : 0xff22c55e) : 0xff64748b;
        GradientDrawable dot = new GradientDrawable();
        dot.setShape(GradientDrawable.OVAL);
        dot.setColor(dotColor);
        compactDot.setBackground(dot);
        statusDot.setBackground(dot.getConstantState() != null ? dot.getConstantState().newDrawable() : dot);

        int playGlyph = (active && !paused) ? GLYPH_PAUSE : GLYPH_PLAY;
        String playDesc = !active ? "Start Automation Manager"
            : (paused ? "Resume Automation Manager" : "Pause Automation Manager");
        int playFill = (active && !paused)
            ? (dark ? 0xffb45309 : 0xffd97706)
            : Theme.accentFill();
        compactPlayBtn.setGlyph(playGlyph, playDesc);
        compactPlayBtn.setColors(playFill, Color.WHITE);
        playPauseBtn.setGlyph(playGlyph, playDesc);
        playPauseBtn.setColors(playFill, Color.WHITE);

        compactStopBtn.setVisibility(active ? View.VISIBLE : View.GONE);
        int stopFill = active ? (dark ? 0xffa93740 : 0xffb3261e) : (dark ? 0x22475569 : 0x181f2937);
        int stopInk = active ? Color.WHITE : (dark ? 0xff64748b : 0xff94a3b8);
        compactStopBtn.setColors(stopFill, stopInk);
        stopBtn.setColors(stopFill, stopInk);
        stopBtn.setEnabled(active);
        stopBtn.setAlpha(active ? 1f : 0.45f);

        String state = !active ? "Idle" : (paused ? "Paused" : "Running");
        String multi = AutomationManagerMultiAccount.running() ? AutomationManagerMultiAccount.statusText() : "";
        String activity = AutomationManager.active() ? AutomationManager.currentActivityStatus() : "";
        String emptyFallback = AutomationManager.activities().isEmpty() ? "Add an activity first" : "Starting activity…";
        String compact = !multi.isEmpty() ? (paused ? "Paused" : multi)
            : (activity.isEmpty() ? (active && !paused ? emptyFallback : state) : (paused ? "Paused" : activity));
        if (!compact.contentEquals(compactText.getText())) compactText.setText(compact);

        String detail = !active ? "Tap Play to start"
            : (paused ? "Paused · tap Play to resume"
                : (!multi.isEmpty() ? multi : (activity.isEmpty() ? emptyFallback : activity)));
        if (!detail.contentEquals(statusDetail.getText())) statusDetail.setText(detail);
    }

    private LayoutParams lp(int w, int h, int l, int t, int r, int b) {
        LayoutParams params = new LayoutParams(w, h);
        params.setMargins(l, t, r, b);
        return params;
    }

    private int dp(int value) {
        return Theme.dp(getContext(), value);
    }

    private static final class GlyphButton extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();
        private int glyph;
        private int fill;
        private int ink = Color.WHITE;
        private final int sizeDp;

        GlyphButton(Context context, int glyph, int sizeDp, String description) {
            super(context);
            this.glyph = glyph;
            this.sizeDp = sizeDp;
            setClickable(true);
            setFocusable(true);
            setContentDescription(description);
        }

        void setGlyph(int glyph, String description) {
            if (this.glyph != glyph) {
                this.glyph = glyph;
                invalidate();
            }
            if (!TextUtils.equals(getContentDescription(), description)) setContentDescription(description);
        }

        void setColors(int fill, int ink) {
            if (this.fill != fill || this.ink != ink) {
                this.fill = fill;
                this.ink = ink;
                invalidate();
            }
        }

        @Override protected void onDraw(Canvas c) {
            float w = getWidth(), h = getHeight();
            float r = Math.min(w, h) * 0.28f;
            if (Color.alpha(fill) > 0) {
                paint.setStyle(Paint.Style.FILL);
                paint.setColor(fill);
                rect.set(0, 0, w, h);
                c.drawRoundRect(rect, r, r, paint);
            }
            float cx = w / 2f, cy = h / 2f;
            float s = Math.min(w, h) * (sizeDp >= 30 ? 0.26f : 0.28f);
            paint.setColor(ink);
            paint.setStyle(Paint.Style.FILL);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            switch (glyph) {
                case GLYPH_PLAY: {
                    path.reset();
                    path.moveTo(cx - s * 0.65f, cy - s);
                    path.lineTo(cx + s * 0.95f, cy);
                    path.lineTo(cx - s * 0.65f, cy + s);
                    path.close();
                    c.drawPath(path, paint);
                    break;
                }
                case GLYPH_PAUSE: {
                    float barW = s * 0.45f;
                    rect.set(cx - s * 0.7f, cy - s * 0.9f, cx - s * 0.7f + barW, cy + s * 0.9f);
                    c.drawRoundRect(rect, barW * 0.35f, barW * 0.35f, paint);
                    rect.set(cx + s * 0.25f, cy - s * 0.9f, cx + s * 0.25f + barW, cy + s * 0.9f);
                    c.drawRoundRect(rect, barW * 0.35f, barW * 0.35f, paint);
                    break;
                }
                case GLYPH_STOP: {
                    rect.set(cx - s * 0.8f, cy - s * 0.8f, cx + s * 0.8f, cy + s * 0.8f);
                    c.drawRoundRect(rect, s * 0.22f, s * 0.22f, paint);
                    break;
                }
                case GLYPH_SETTINGS: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(2f, s * 0.32f));
                    c.drawCircle(cx, cy, s * 0.65f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    for (int i = 0; i < 6; i++) {
                        double a = i * Math.PI / 3.0;
                        float tx = cx + (float) Math.cos(a) * s * 0.95f;
                        float ty = cy + (float) Math.sin(a) * s * 0.95f;
                        c.drawCircle(tx, ty, Math.max(1.8f, s * 0.22f), paint);
                    }
                    break;
                }
                case GLYPH_STATS: {
                    paint.setStrokeWidth(Math.max(2f, s * 0.24f));
                    c.drawLine(cx - s * 0.7f, cy + s * 0.75f, cx - s * 0.7f, cy + s * 0.15f, paint);
                    c.drawLine(cx, cy + s * 0.75f, cx, cy - s * 0.3f, paint);
                    c.drawLine(cx + s * 0.7f, cy + s * 0.75f, cx + s * 0.7f, cy - s * 0.8f, paint);
                    break;
                }
                case GLYPH_EXPAND:
                case GLYPH_COLLAPSE: {
                    paint.setStyle(Paint.Style.STROKE);
                    paint.setStrokeWidth(Math.max(2f, s * 0.34f));
                    float dir = glyph == GLYPH_EXPAND ? 1f : -1f;
                    path.reset();
                    path.moveTo(cx - s * 0.8f, cy - dir * s * 0.35f);
                    path.lineTo(cx, cy + dir * s * 0.45f);
                    path.lineTo(cx + s * 0.8f, cy - dir * s * 0.35f);
                    c.drawPath(path, paint);
                    break;
                }
            }
        }
    }
}
