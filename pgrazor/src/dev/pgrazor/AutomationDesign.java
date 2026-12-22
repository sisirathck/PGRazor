package dev.pgrazor;

import android.content.Context;
import android.content.res.ColorStateList;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.view.Gravity;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.SeekBar;
import android.widget.TextView;

/**
 * 3-tier dark-slate &amp; teal visual design system for Automation Manager, with matching Light
 * theme tokens. Pure native Android {@link GradientDrawable} and {@link Canvas} drawing.
 */
final class AutomationDesign {
    private AutomationDesign() {}

    static boolean dark() { return Theme.dark(); }

    // 3-tier elevation palette
    static int tier0Canvas()       { return dark() ? 0xFF0D1114 : 0xFFEEF2F5; }
    static int tier1Card()         { return dark() ? 0xFF141A1F : 0xFFFFFFFF; }
    static int tier1Stroke()       { return dark() ? 0xFF232D35 : 0xFFD5DFE7; }
    static int tier2Card()         { return dark() ? 0xFF1A2229 : 0xFFF4F7FA; }
    static int tier2Stroke()       { return dark() ? 0xFF2A3640 : 0xFFCAD5DE; }

    // Accents & semantic tokens
    static int teal()              { return dark() ? 0xFF44C8A9 : 0xFF00745C; }
    static int tealFill()          { return dark() ? 0xFF1D8C73 : 0xFF00745C; }
    static int tealSoft()          { return dark() ? 0xFF142D2A : 0xFFE2F4EF; }
    static int tealSoftStroke()    { return dark() ? 0xFF24594E : 0xFFA4D8CB; }
    static int textPrimary()       { return dark() ? 0xFFF0F4F8 : 0xFF16212C; }
    static int textMuted()         { return dark() ? 0xFF8B9AA8 : 0xFF566776; }
    static int textEyebrow()       { return dark() ? 0xFF7A8B99 : 0xFF5B6C7B; }
    static int amber()             { return dark() ? 0xFFE5A93C : 0xFF9A5B00; }
    static int amberSoft()         { return dark() ? 0xFF2A2112 : 0xFFFFF4E0; }
    static int amberStroke()       { return dark() ? 0xFF5E4619 : 0xFFE5C180; }
    static int danger()            { return dark() ? 0xFFF07A72 : 0xFFB3261E; }
    static int dangerFill()        { return dark() ? 0xFFA93740 : 0xFFB3261E; }
    static int success()           { return dark() ? 0xFF4ED8A0 : 0xFF0F7B53; }
    static int successSoft()       { return dark() ? 0xFF112C22 : 0xFFE3F5EC; }
    static int successStroke()     { return dark() ? 0xFF1E5740 : 0xFF9FD5BA; }

    static int dp(Context c, float v) { return Theme.dp(c, v); }

    static GradientDrawable card(Context c, int fill, int stroke, float radiusDp) {
        GradientDrawable d = new GradientDrawable();
        d.setColor(fill);
        d.setCornerRadius(dp(c, radiusDp));
        if (stroke != 0) d.setStroke(Math.max(1, dp(c, 1)), stroke);
        return d;
    }

    static GradientDrawable tier1Background(Context c) {
        return card(c, tier1Card(), tier1Stroke(), 14f);
    }

    static GradientDrawable tier2Background(Context c) {
        return card(c, tier2Card(), tier2Stroke(), 10f);
    }

    static GradientDrawable tier2ActiveBackground(Context c) {
        return card(c, tealSoft(), teal(), 10f);
    }

    static GradientDrawable tealSoftBackground(Context c, float radiusDp) {
        return card(c, tealSoft(), tealSoftStroke(), radiusDp);
    }

    static GradientDrawable amberSoftBackground(Context c, float radiusDp) {
        return card(c, amberSoft(), amberStroke(), radiusDp);
    }

    static GradientDrawable successSoftBackground(Context c, float radiusDp) {
        return card(c, successSoft(), successStroke(), radiusDp);
    }

    static GradientDrawable primaryButtonBackground(Context c, boolean dangerMode) {
        return card(c, dangerMode ? dangerFill() : tealFill(), 0, 10f);
    }

    static TextView eyebrow(Context c, String text) {
        TextView t = new TextView(c);
        t.setText(text.toUpperCase(java.util.Locale.ROOT));
        t.setTextSize(11f);
        t.setTypeface(Typeface.create("sans-serif-medium", Typeface.BOLD));
        t.setLetterSpacing(0.08f);
        t.setTextColor(textEyebrow());
        t.setSingleLine(true);
        t.setEllipsize(TextUtils.TruncateAt.END);
        return t;
    }

    static TextView pill(Context c, String text, int textColor, int fill, int stroke) {
        TextView p = new TextView(c);
        p.setText(text);
        p.setTextSize(11f);
        p.setTypeface(Theme.medium());
        p.setTextColor(textColor);
        p.setSingleLine(true);
        p.setEllipsize(TextUtils.TruncateAt.END);
        p.setGravity(Gravity.CENTER);
        p.setPadding(dp(c, 8), dp(c, 3), dp(c, 8), dp(c, 3));
        p.setBackground(card(c, fill, stroke, 999f));
        return p;
    }

    static TextView tealPill(Context c, String text) {
        return pill(c, text, teal(), tealSoft(), tealSoftStroke());
    }

    static TextView mutedPill(Context c, String text) {
        return pill(c, text, textMuted(), tier1Card(), tier2Stroke());
    }

    static TextView amberPill(Context c, String text) {
        return pill(c, text, amber(), amberSoft(), amberStroke());
    }

    static TextView successPill(Context c, String text) {
        return pill(c, text, success(), successSoft(), successStroke());
    }

    static void stylePill(Context c, TextView pill, int textColor, int fill, int stroke) {
        pill.setTextColor(textColor);
        pill.setBackground(card(c, fill, stroke, 999f));
    }

    static void styleSeekBar(SeekBar bar) {
        bar.setProgressTintList(ColorStateList.valueOf(teal()));
        bar.setThumbTintList(ColorStateList.valueOf(teal()));
        bar.setProgressBackgroundTintList(ColorStateList.valueOf(tier2Stroke()));
    }

    static View divider(Context c) {
        View v = new View(c);
        v.setBackgroundColor(tier1Stroke());
        return v;
    }

    static LinearLayout amberBanner(Context c, String text) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(c, 10), dp(c, 7), dp(c, 10), dp(c, 7));
        row.setBackground(amberSoftBackground(c, 8f));
        TextView tv = new TextView(c);
        tv.setText("⚠  " + text);
        tv.setTextSize(11.5f);
        tv.setTypeface(Theme.medium());
        tv.setTextColor(amber());
        tv.setLineSpacing(dp(c, 1.5f), 1.05f);
        row.addView(tv, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    /** Crisp 6-dot vertical drag grip handle (⋮⋮). */
    static final class GripDots extends View {
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);

        GripDots(Context c, String label) {
            super(c);
            setContentDescription("Drag to reorder " + label);
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float cx = getWidth() / 2f;
            float cy = getHeight() / 2f;
            float dx = dp(getContext(), 2.8f);
            float dy = dp(getContext(), 4.5f);
            float r = dp(getContext(), 1.35f);
            paint.setColor(textMuted());
            paint.setStyle(Paint.Style.FILL);
            for (int row = -1; row <= 1; row++) {
                canvas.drawCircle(cx - dx, cy + row * dy, r, paint);
                canvas.drawCircle(cx + dx, cy + row * dy, r, paint);
            }
        }
    }

    /** 28dp soft-teal icon badge with crisp custom-drawn vector glyph. */
    static final class SectionIcon extends View {
        static final int KIND_CATCH = 0;
        static final int KIND_WALK = 1;
        static final int KIND_BAG = 2;
        static final int KIND_GYM = 3;
        static final int KIND_BREAKS = 4;
        static final int KIND_LINKS = 5;

        private final int kind;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        SectionIcon(Context c, int kind) {
            super(c);
            this.kind = kind;
            setBackground(tealSoftBackground(c, 8f));
        }

        void applyTheme() {
            setBackground(tealSoftBackground(getContext(), 8f));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float w = getWidth(), h = getHeight();
            float cx = w / 2f, cy = h / 2f;
            float s = Math.min(w, h) * 0.27f;
            float stroke = Math.max(1.5f, dp(getContext(), 1.6f));
            paint.setColor(teal());
            paint.setStyle(Paint.Style.STROKE);
            paint.setStrokeWidth(stroke);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            switch (kind) {
                case KIND_CATCH:
                    canvas.drawCircle(cx, cy, s, paint);
                    canvas.drawLine(cx - s, cy, cx + s, cy, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx, cy, s * 0.28f, paint);
                    break;
                case KIND_WALK:
                    path.reset();
                    path.moveTo(cx + s * 0.1f, cy - s * 0.95f);
                    path.lineTo(cx - s * 0.65f, cy + s * 0.1f);
                    path.lineTo(cx + s * 0.05f, cy + s * 0.1f);
                    path.lineTo(cx - s * 0.1f, cy + s * 0.95f);
                    path.lineTo(cx + s * 0.65f, cy - s * 0.1f);
                    path.lineTo(cx - s * 0.05f, cy - s * 0.1f);
                    path.close();
                    canvas.drawPath(path, paint);
                    break;
                case KIND_BAG:
                    rect.set(cx - s * 0.8f, cy - s * 0.45f, cx + s * 0.8f, cy + s * 0.85f);
                    canvas.drawRoundRect(rect, dp(getContext(), 2), dp(getContext(), 2), paint);
                    rect.set(cx - s * 0.4f, cy - s * 0.9f, cx + s * 0.4f, cy - s * 0.15f);
                    canvas.drawArc(rect, 180, 180, false, paint);
                    break;
                case KIND_GYM:
                    path.reset();
                    path.moveTo(cx, cy - s * 0.95f);
                    path.lineTo(cx + s * 0.8f, cy - s * 0.5f);
                    path.lineTo(cx + s * 0.68f, cy + s * 0.25f);
                    path.quadTo(cx + s * 0.45f, cy + s * 0.72f, cx, cy + s * 0.95f);
                    path.quadTo(cx - s * 0.45f, cy + s * 0.72f, cx - s * 0.68f, cy + s * 0.25f);
                    path.lineTo(cx - s * 0.8f, cy - s * 0.5f);
                    path.close();
                    canvas.drawPath(path, paint);
                    break;
                case KIND_BREAKS:
                    canvas.drawCircle(cx, cy, s * 0.9f, paint);
                    canvas.drawLine(cx, cy, cx, cy - s * 0.5f, paint);
                    canvas.drawLine(cx, cy, cx + s * 0.4f, cy + s * 0.25f, paint);
                    break;
                default:
                    canvas.drawLine(cx - s * 0.7f, cy + s * 0.7f, cx + s * 0.7f, cy - s * 0.7f, paint);
                    canvas.drawLine(cx + s * 0.15f, cy - s * 0.7f, cx + s * 0.7f, cy - s * 0.7f, paint);
                    canvas.drawLine(cx + s * 0.7f, cy - s * 0.7f, cx + s * 0.7f, cy - s * 0.15f, paint);
                    canvas.drawLine(cx - s * 0.75f, cy - s * 0.1f, cx - s * 0.75f, cy + s * 0.75f, paint);
                    canvas.drawLine(cx - s * 0.75f, cy + s * 0.75f, cx + s * 0.1f, cy + s * 0.75f, paint);
                    break;
            }
        }
    }

    /** Clean horizontal segmented control row with teal active selection. */
    static LinearLayout segmentedControl(Context c, String[] labels, int selectedIndex, final IntListener onSelect) {
        LinearLayout bar = new LinearLayout(c);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setPadding(dp(c, 3), dp(c, 3), dp(c, 3), dp(c, 3));
        bar.setBackground(card(c, tier1Card(), tier2Stroke(), 8f));
        final TextView[] items = new TextView[labels.length];
        final Runnable paint = () -> {
            int sel = ((Integer) bar.getTag()) != null ? (Integer) bar.getTag() : 0;
            for (int i = 0; i < items.length; i++) {
                boolean active = i == sel;
                items[i].setTextColor(active ? teal() : textMuted());
                items[i].setTypeface(active ? Theme.medium() : Typeface.DEFAULT);
                items[i].setBackground(active ? card(c, tealSoft(), tealSoftStroke(), 6f) : null);
            }
        };
        bar.setTag(selectedIndex);
        for (int i = 0; i < labels.length; i++) {
            final int idx = i;
            TextView tv = new TextView(c);
            tv.setText(labels[i]);
            tv.setTextSize(12f);
            tv.setGravity(Gravity.CENTER);
            tv.setSingleLine(true);
            tv.setEllipsize(TextUtils.TruncateAt.END);
            tv.setMinimumHeight(dp(c, 32));
            tv.setPadding(dp(c, 6), dp(c, 4), dp(c, 6), dp(c, 4));
            tv.setClickable(true);
            tv.setFocusable(true);
            tv.setOnClickListener(v -> {
                bar.setTag(idx);
                paint.run();
                if (onSelect != null) onSelect.onSelected(idx);
            });
            items[i] = tv;
            bar.addView(tv, new LinearLayout.LayoutParams(0, -2, 1f));
        }
        paint.run();
        return bar;
    }

    interface IntListener {
        void onSelected(int index);
    }

    /** Flat clickable row inside a Tier-2 card (label, right value, optional chevron). */
    static LinearLayout subRow(Context c, LinearLayout parent, String label,
                               TextView[] outValue, boolean showDropdown, boolean showChevron,
                               View.OnClickListener click) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(c, 42));
        row.setPadding(dp(c, 10), dp(c, 7), dp(c, 10), dp(c, 7));
        row.setClickable(click != null);
        row.setFocusable(click != null);
        if (click != null) row.setOnClickListener(click);
        row.setBackground(SettingsUi.ripple(card(c, tier1Card(), tier2Stroke(), 8f)));

        TextView title = new TextView(c);
        title.setText(label);
        title.setTextSize(13f);
        title.setTypeface(Theme.medium());
        title.setTextColor(textPrimary());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        row.addView(title, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView value = new TextView(c);
        value.setTextSize(12.5f);
        value.setTypeface(Theme.medium());
        value.setTextColor(teal());
        value.setSingleLine(true);
        value.setEllipsize(TextUtils.TruncateAt.END);
        value.setPadding(dp(c, 8), 0, dp(c, showDropdown || showChevron ? 6 : 0), 0);
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        if (outValue != null && outValue.length > 0) outValue[0] = value;

        if (showDropdown) {
            TextView caret = new TextView(c);
            caret.setText("▾");
            caret.setTextSize(11.5f);
            caret.setTextColor(textMuted());
            row.addView(caret, new LinearLayout.LayoutParams(-2, -2));
        } else if (showChevron) {
            SettingsUi.Chevron chevron = new SettingsUi.Chevron(c);
            row.addView(chevron, new LinearLayout.LayoutParams(dp(c, 13), dp(c, 13)));
        }

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, 6);
        parent.addView(row, lp);
        return row;
    }

    /** Muted upcoming row showing a future backend control cleanly with a "Coming soon" pill. */
    static LinearLayout pendingRow(Context c, LinearLayout parent, String label, String detail) {
        LinearLayout row = new LinearLayout(c);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setMinimumHeight(dp(c, 40));
        row.setPadding(dp(c, 10), dp(c, 7), dp(c, 10), dp(c, 7));
        row.setBackground(card(c, tier1Card(), tier2Stroke(), 8f));
        row.setAlpha(0.72f);

        LinearLayout left = new LinearLayout(c);
        left.setOrientation(LinearLayout.VERTICAL);
        TextView title = new TextView(c);
        title.setText(label);
        title.setTextSize(12.5f);
        title.setTypeface(Theme.medium());
        title.setTextColor(textPrimary());
        title.setSingleLine(true);
        title.setEllipsize(TextUtils.TruncateAt.END);
        left.addView(title);
        if (detail != null && !detail.isEmpty()) {
            TextView sub = new TextView(c);
            sub.setText(detail);
            sub.setTextSize(11f);
            sub.setTextColor(textMuted());
            sub.setMaxLines(2);
            sub.setEllipsize(TextUtils.TruncateAt.END);
            left.addView(sub);
        }
        row.addView(left, new LinearLayout.LayoutParams(0, -2, 1f));

        TextView badge = mutedPill(c, "Coming soon");
        LinearLayout.LayoutParams blp = new LinearLayout.LayoutParams(-2, -2);
        blp.leftMargin = dp(c, 8);
        row.addView(badge, blp);

        LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(-1, -2);
        lp.topMargin = dp(c, 6);
        parent.addView(row, lp);
        return row;
    }

    /** Crisp neutral color helper for transparent or hairline usage. */
    static int transparent() { return Color.TRANSPARENT; }
}
