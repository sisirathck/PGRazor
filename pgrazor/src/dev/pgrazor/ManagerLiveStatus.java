package dev.pgrazor;

import android.content.Context;
import android.graphics.Color;
import android.text.TextUtils;
import android.view.View;
import android.widget.Button;
import android.widget.TextView;
import dev.pgrazor.AutomationEvaluator.Decision;
import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.Date;
import java.util.Locale;

/** Renders the plan controls and records changes to the live dashboard status. */
final class ManagerLiveStatus {
    private final Button startStop;
    private final Button pause;
    private final Button skip;
    private final SettingsUi.Dot dot;
    private final TextView badge;
    private final TextView log;
    private final ArrayDeque<String> history = new ArrayDeque<>();
    private final SimpleDateFormat clock = new SimpleDateFormat("HH:mm:ss", Locale.getDefault());
    private String previous;

    ManagerLiveStatus(Button startStop, Button pause, Button skip, SettingsUi.Dot dot, TextView badge, TextView log) {
        this.startStop = startStop;
        this.pause = pause;
        this.skip = skip;
        this.dot = dot;
        this.badge = badge;
        this.log = log;
    }

    void applyTheme(boolean running) {
        Context ui = startStop.getContext();
        startStop.setBackground(SettingsUi.ripple(AutomationDesign.primaryButtonBackground(ui, running)));
        startStop.setTextColor(Color.WHITE);
        log.setTypeface(Theme.mono());
        log.setTextColor(AutomationDesign.dark() ? 0xFFB7F5D5 : 0xFF0F5C43);
    }

    void refresh(AutomationEvaluator.State state, Decision decision) {
        boolean multiRunning = AutomationManagerMultiAccount.running();
        boolean running = state.active || multiRunning;
        String action = multiRunning ? AutomationManagerMultiAccount.status() : state.liveAction;
        String label = action.isEmpty() && !running ? decision.action : action;
        String buttonText = multiRunning ? "■   Stop Multi-Account" : (running ? "■   Stop plan" : "▶   Start plan");
        if (!TextUtils.equals(startStop.getText(), buttonText)) {
            startStop.setText(buttonText);
            applyTheme(running);
        }
        boolean visitInterrupted = AutomationManagerMultiAccount.awaitingResume();
        pause.setVisibility(state.active || visitInterrupted ? View.VISIBLE : View.GONE);
        setText(pause, AutomationManager.pauseRequested() || visitInterrupted ? "Resume" : "Pause");
        skip.setVisibility(state.active ? View.VISIBLE : View.GONE);
        skip.setEnabled(AutomationManager.canSkip());
        skip.setAlpha(skip.isEnabled() ? 1f : .45f);

        boolean warn = !decision.warnings.isEmpty();
        dot.setColor(running ? AutomationDesign.success()
            : warn ? AutomationDesign.amber() : AutomationDesign.textMuted());
        setText(badge, label);
        badge.setTextColor(running ? AutomationDesign.success()
            : warn ? AutomationDesign.amber() : AutomationDesign.textPrimary());

        StringBuilder status = new StringBuilder(running && AutomationManager.breaking() ? "Break" : label);
        String next = AutomationManager.nextActivityTitle();
        if (running && !next.isEmpty()) status.append('\n').append("Next  ·  ").append(next);
        if (!decision.reason.isEmpty()) status.append('\n').append(decision.reason);
        if (!decision.blockedBy.isEmpty()) status.append("  [").append(decision.blockedBy).append(']');
        for (String warning : decision.warnings) status.append('\n').append("⚠ ").append(warning);
        if (running && state.vgpEnabled) {
            String vgp = Control.vgpStatus();
            if (!action.equals(vgp)) status.append('\n').append(vgp);
        }
        String value = status.toString();
        if (!value.equals(previous)) {
            previous = value;
            history.addFirst(clock.format(new Date()) + "  " + value);
            if (history.size() > 30) history.removeLast();
            log.setText(TextUtils.join("\n\n", history));
        }
    }

    static void setText(TextView view, CharSequence text) {
        if (!TextUtils.equals(view.getText(), text)) view.setText(text);
    }
}
