package dev.pgrazor;

import android.app.AlertDialog;
import android.content.Context;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

/** A full-width help target so the small info symbol never needs a precise tap. */
final class OptionHelp {
    private OptionHelp() {}

    static void add(LinearLayout parent, String title, String details) {
        Context context = parent.getContext();
        TextView row = new TextView(context);
        row.setText("ⓘ   " + title);
        row.setContentDescription("Help with " + title);
        row.setTextSize(15);
        row.setTypeface(Theme.medium());
        row.setGravity(Gravity.CENTER_VERTICAL);
        int inset = Theme.dp(context, 12);
        row.setPadding(inset, inset, inset, inset);
        row.setMinHeight(Theme.dp(context, 48));
        row.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(Theme.rippleColor()),
            Theme.shape(context, Theme.accentSoft(), 0, 12), null));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.setMargins(0, inset, 0, Theme.dp(context, 4));
        parent.addView(row, params);
        row.setOnClickListener(v -> {
            AlertDialog help = new AlertDialog.Builder(context).setTitle(title)
                .setMessage(details).setPositiveButton("Got it", null).show();
            Theme.chrome(help);
            Theme.card(help);
        });
    }
}
