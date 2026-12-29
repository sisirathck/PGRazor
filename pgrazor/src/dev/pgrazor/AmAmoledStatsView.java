package dev.pgrazor;

import android.content.Context;
import android.graphics.Color;
import android.os.Build;
import android.os.SystemClock;
import android.text.TextUtils;
import android.text.format.DateUtils;
import android.view.Gravity;
import android.view.KeyEvent;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import java.text.NumberFormat;
import java.util.Locale;

/** An opaque, non-animated cover in the game's own window, with one paced display update. */
final class AmAmoledStatsView extends FrameLayout {
    private static final int INK = 0xffaaaaaa;
    private static final int MUTED = 0xff888888;
    private static final String UNKNOWN = "—";

    private final AmAmoledSession session;
    private final Runnable exit;
    private final NumberFormat numbers = NumberFormat.getIntegerInstance();
    private final TextView account, xp, dust, caught, elapsed, stops, km;
    private String verifiedAccountName;
    private boolean requested;
    private AmAmoledSession.Totals displayed;
    private long displayedSeconds = -1;
    private final Runnable tick = this::refresh;

    AmAmoledStatsView(Context context, AmAmoledSession session, Runnable exit) {
        super(context);
        this.session = session;
        this.exit = exit;
        requested = SessionStats.requestAmoledBaseline(session);
        setBackgroundColor(Color.BLACK);
        setKeepScreenOn(true);
        setFocusableInTouchMode(true);
        setClickable(true);
        if (Build.VERSION.SDK_INT >= 28) setAccessibilityPaneTitle("AMOLED stats");

        ScrollView scroll = new ScrollView(context);
        scroll.setFillViewport(true);
        scroll.setFitsSystemWindows(true);
        scroll.setVerticalScrollBarEnabled(false);
        scroll.setOverScrollMode(OVER_SCROLL_NEVER);
        addView(scroll, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT));

        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        content.setPadding(dp(24), dp(16), dp(24), dp(16));
        content.setGravity(Gravity.CENTER);
        scroll.addView(content);

        account = new TextView(context);
        account.setTextColor(INK);
        account.setTextSize(16);
        account.setTypeface(Theme.medium());
        account.setGravity(Gravity.CENTER);
        account.setMaxLines(2);
        account.setEllipsize(TextUtils.TruncateAt.END);
        if (Build.VERSION.SDK_INT >= 28) account.setAccessibilityHeading(true);
        LinearLayout.LayoutParams accountLayout = new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT);
        accountLayout.bottomMargin = dp(12);
        content.addView(account, accountLayout);

        xp = addMetric(content, "XP gained");
        dust = addMetric(content, "Stardust gained");
        caught = addMetric(content, "Pokémon caught");
        elapsed = addMetric(content, "Elapsed time");
        stops = addMetric(content, "PokéStops spun");
        km = addMetric(content, "Distance walked");

        TextView done = new TextView(context);
        done.setText("Exit AMOLED");
        done.setTextSize(14);
        done.setTextColor(INK);
        done.setGravity(Gravity.CENTER);
        done.setMinHeight(dp(48));
        done.setPadding(dp(16), 0, dp(16), 0);
        done.setFocusable(true);
        done.setOnClickListener(v -> exit.run());
        LinearLayout.LayoutParams doneLayout = new LinearLayout.LayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT);
        doneLayout.topMargin = dp(16);
        content.addView(done, doneLayout);
    }

    private TextView addMetric(LinearLayout content, String label) {
        Context context = getContext();
        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0, dp(4), 0, dp(4));

        TextView name = new TextView(context);
        name.setText(label);
        name.setTextColor(MUTED);
        name.setTextSize(14);
        name.setPadding(0, 0, dp(12), 0);
        row.addView(name, new LinearLayout.LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));

        TextView value = new TextView(context);
        value.setText(UNKNOWN);
        value.setTextColor(INK);
        value.setTextSize(16);
        value.setTypeface(Theme.mono());
        value.setGravity(Gravity.END);
        value.setId(generateViewId());
        name.setLabelFor(value.getId());
        row.addView(value);
        content.addView(row, new LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        return value;
    }

    @Override protected void onAttachedToWindow() {
        super.onAttachedToWindow();
        requestFocus();
        refresh();
    }

    @Override protected void onDetachedFromWindow() {
        removeCallbacks(tick);
        super.onDetachedFromWindow();
    }

    @Override public boolean dispatchKeyEvent(KeyEvent event) {
        if (event.getKeyCode() != KeyEvent.KEYCODE_BACK) return super.dispatchKeyEvent(event);
        if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) exit.run();
        return true;
    }

    void close() {
        removeCallbacks(tick);
        SessionStats.closeAmoled(session);
    }

    private void refresh() {
        if (!SessionStats.amoledActive(session)) {
            post(() -> { if (isAttachedToWindow()) exit.run(); });
            return;
        }
        if (!requested) requested = SessionStats.requestAmoledBaseline(session);
        long elapsedMs = session.elapsedMs(SystemClock.elapsedRealtime());
        if (!Control.pocketBlackout()) {
            String name = accountName();
            if (!TextUtils.equals(account.getText(), name)) account.setText(name);
            AmAmoledSession.Totals totals = session.totals();
            if (totals != displayed) {
                setNumber(xp, totals.xp, displayed == null ? -1 : displayed.xp);
                setNumber(dust, totals.dust, displayed == null ? -1 : displayed.dust);
                setNumber(caught, totals.caught, displayed == null ? -1 : displayed.caught);
                setNumber(stops, totals.stops, displayed == null ? -1 : displayed.stops);
                if (displayed == null || totals.km != displayed.km) {
                    km.setText(String.format(Locale.US, "%.2f km", totals.km));
                }
                displayed = totals;
            }
            long seconds = elapsedMs / 1000L;
            if (seconds != displayedSeconds) {
                elapsed.setText(DateUtils.formatElapsedTime(seconds));
                displayedSeconds = seconds;
            }
        }
        postDelayed(tick, 1000L - elapsedMs % 1000L);
    }

    private String accountName() {
        boolean verified = AccountProfiles.verified();
        if (!verified) verifiedAccountName = null;
        if (Control.concealUsername()) return Control.concealUsernameText();
        if (!verified) return "Account unavailable";
        if (verifiedAccountName == null) {
            AccountProfileStore store = AccountProfiles.store();
            AccountProfileStore.Profile profile = store == null ? null : store.get(AccountProfiles.currentId());
            if (profile == null) return "Account unavailable";
            verifiedAccountName = profile.trainer.isEmpty() ? profile.label : profile.trainer;
        }
        return verifiedAccountName;
    }

    private void setNumber(TextView view, long value, long before) {
        if (value != before) view.setText(value < 0 ? UNKNOWN : numbers.format(value));
    }

    private int dp(int value) {
        return Theme.dp(getContext(), value);
    }
}
