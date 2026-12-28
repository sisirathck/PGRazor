package dev.pgrazor;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.Context;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Path;
import android.graphics.RectF;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.text.TextUtils;
import android.transition.TransitionManager;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.HorizontalScrollView;
import android.widget.LinearLayout;
import android.widget.PopupMenu;
import android.widget.TextView;
import android.widget.Toast;
import dev.pgrazor.AutomationManagerPreferences.BarIcon;
import java.util.ArrayList;
import java.util.List;

/**
 * Redesigned, expandable/contractable floating Automation Manager bar with dynamic content-fit
 * borders, live activity status, Play/Pause/Skip/Stop controls, and a configurable bottom icon strip.
 */
final class AmFloatingBar extends LinearLayout {
    private static final int GLYPH_PLAY = 1;
    private static final int GLYPH_PAUSE = 2;
    private static final int GLYPH_SKIP = 3;
    private static final int GLYPH_STOP = 4;
    private static final int GLYPH_EXPAND = 5;
    private static final int GLYPH_COLLAPSE = 6;
    private static final int GLYPH_AM_SETTINGS = 10;
    private static final int GLYPH_SETTINGS = 11;
    private static final int GLYPH_OVERLAY = 12;
    private static final int GLYPH_AMOLED = 13;
    private static final int GLYPH_LOCAL_TIME = 14;
    private static final int GLYPH_PRESET = 15;
    private static final int GLYPH_AUTO_RESUME = 16;

    private final Activity activity;
    private final Runnable onRefresh;
    private View.OnTouchListener dragListener;

    // Compact pill views
    private final LinearLayout compactRow;
    private final GlyphButton compactPlayBtn;
    private final GlyphButton compactRestartBtn;
    private final View compactDot;
    private final TextView compactText;
    private final GlyphButton compactExpandBtn;

    // Expanded card views
    private final LinearLayout expandedBox;
    private final LinearLayout controlRail;
    private final GlyphButton playPauseBtn;
    private final GlyphButton restartBtn;
    private final GlyphButton skipBtn;
    private final GlyphButton stopBtn;
    private final LinearLayout statusPanel;
    private final View statusDot;
    private final TextView headerTitle;
    private final TextView cyclePill;
    private final TextView statusDetail;
    private final TextView catchDetailView;
    private final GlyphButton collapseBtn;
    private final View stripDivider;
    private final HorizontalScrollView iconScroll;
    private final LinearLayout iconRow;

    private final List<IconTile> iconTiles = new ArrayList<>();
    private String appliedIconKey = "";
    private int appliedLook = -1;
    private int appliedScale = -1;
    private boolean appliedExpanded;
    private boolean layoutInitialized;

    AmFloatingBar(Activity activity, Runnable onRefresh) {
        super(activity);
        this.activity = activity;
        this.onRefresh = onRefresh;
        setOrientation(VERTICAL);
        setClipChildren(false);
        setClipToPadding(false);
        setElevation(dp(6));
        setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);

        // --- Compact pill row ---
        compactRow = new LinearLayout(activity);
        compactRow.setOrientation(HORIZONTAL);
        compactRow.setGravity(Gravity.CENTER_VERTICAL);
        compactRow.setPadding(dp(6), dp(5), dp(6), dp(5));

        compactPlayBtn = new GlyphButton(activity, GLYPH_PLAY, dp(32), dp(32));
        compactPlayBtn.setOnClickListener(v -> togglePlayPause());
        compactRow.addView(compactPlayBtn, new LayoutParams(dp(32), dp(32)));

        compactRestartBtn = new GlyphButton(activity, GLYPH_AUTO_RESUME, dp(28), dp(28));
        compactRestartBtn.setContentDescription("Start over from step 1");
        compactRestartBtn.setOnClickListener(v -> startOverFromBeginning());
        LayoutParams cRestartLp = new LayoutParams(dp(28), dp(28));
        cRestartLp.leftMargin = dp(4);
        compactRow.addView(compactRestartBtn, cRestartLp);

        LinearLayout compactInfo = new LinearLayout(activity);
        compactInfo.setOrientation(HORIZONTAL);
        compactInfo.setGravity(Gravity.CENTER_VERTICAL);
        compactInfo.setPadding(dp(8), dp(2), dp(6), dp(2));
        compactInfo.setClickable(true);
        compactInfo.setFocusable(true);
        compactInfo.setOnClickListener(v -> AutomationManagerDialog.show(activity));
        compactDot = dotView(dp(7));
        LayoutParams cDotLp = new LayoutParams(dp(7), dp(7));
        cDotLp.rightMargin = dp(6);
        compactInfo.addView(compactDot, cDotLp);

        compactText = new TextView(activity);
        compactText.setTextSize(12f);
        compactText.setTypeface(Theme.medium());
        compactText.setSingleLine(true);
        compactText.setEllipsize(TextUtils.TruncateAt.END);
        compactText.setIncludeFontPadding(false);
        compactText.setMaxWidth(dp(190));
        compactInfo.addView(compactText, new LayoutParams(-2, -2));
        compactRow.addView(compactInfo, new LayoutParams(-2, -2));

        compactExpandBtn = new GlyphButton(activity, GLYPH_EXPAND, dp(28), dp(28));
        compactExpandBtn.setContentDescription("Expand Activity Manager bar");
        compactExpandBtn.setOnClickListener(v -> setExpanded(true));
        compactRow.addView(compactExpandBtn, new LayoutParams(dp(28), dp(28)));
        addView(compactRow, new LayoutParams(-2, -2));

        // --- Expanded card ---
        expandedBox = new LinearLayout(activity);
        expandedBox.setOrientation(VERTICAL);

        LinearLayout topRow = new LinearLayout(activity);
        topRow.setOrientation(HORIZONTAL);
        topRow.setGravity(Gravity.CENTER_VERTICAL);
        topRow.setPadding(dp(8), dp(7), dp(6), dp(7));

        controlRail = new LinearLayout(activity);
        controlRail.setOrientation(HORIZONTAL);
        controlRail.setGravity(Gravity.CENTER_VERTICAL);
        controlRail.setPadding(dp(2), dp(2), dp(2), dp(2));

        playPauseBtn = new GlyphButton(activity, GLYPH_PLAY, dp(34), dp(34));
        playPauseBtn.setOnClickListener(v -> togglePlayPause());
        controlRail.addView(playPauseBtn, new LayoutParams(dp(34), dp(34)));

        restartBtn = new GlyphButton(activity, GLYPH_AUTO_RESUME, dp(32), dp(32));
        restartBtn.setContentDescription("Start over from step 1");
        restartBtn.setOnClickListener(v -> startOverFromBeginning());
        LayoutParams restartLp = new LayoutParams(dp(32), dp(32));
        restartLp.leftMargin = dp(2);
        controlRail.addView(restartBtn, restartLp);

        skipBtn = new GlyphButton(activity, GLYPH_SKIP, dp(32), dp(32));
        skipBtn.setContentDescription("Skip current activity");
        skipBtn.setOnClickListener(v -> {
            AutomationManager.skipActivity();
            onRefresh.run();
        });
        LayoutParams skipLp = new LayoutParams(dp(32), dp(32));
        skipLp.leftMargin = dp(2);
        controlRail.addView(skipBtn, skipLp);

        stopBtn = new GlyphButton(activity, GLYPH_STOP, dp(32), dp(32));
        stopBtn.setContentDescription("Stop Automation Manager");
        stopBtn.setOnClickListener(v -> {
            if (AutomationManagerMultiAccount.running()) AutomationManagerMultiAccount.stop();
            else AutomationManager.setPresetEnabled(false, null);
            onRefresh.run();
        });
        LayoutParams stopLp = new LayoutParams(dp(32), dp(32));
        stopLp.leftMargin = dp(2);
        controlRail.addView(stopBtn, stopLp);

        topRow.addView(controlRail, new LayoutParams(-2, -2));

        statusPanel = new LinearLayout(activity);
        statusPanel.setOrientation(VERTICAL);
        statusPanel.setGravity(Gravity.CENTER_VERTICAL);
        statusPanel.setClickable(true);
        statusPanel.setFocusable(true);
        statusPanel.setMinimumWidth(dp(168));
        statusPanel.setOnClickListener(v -> AutomationManagerDialog.show(activity));
        LayoutParams statusLp = new LayoutParams(0, -2, 1f);
        statusLp.leftMargin = dp(9);
        statusLp.rightMargin = dp(4);
        statusPanel.setAccessibilityDelegate(buttonRole());

        LinearLayout headerLine = new LinearLayout(activity);
        headerLine.setOrientation(HORIZONTAL);
        headerLine.setGravity(Gravity.CENTER_VERTICAL);

        statusDot = dotView(dp(6));
        LayoutParams dotLp = new LayoutParams(dp(6), dp(6));
        dotLp.rightMargin = dp(5);
        headerLine.addView(statusDot, dotLp);

        headerTitle = new TextView(activity);
        headerTitle.setText("Activity Manager");
        headerTitle.setTextSize(11f);
        headerTitle.setTypeface(Theme.medium());
        headerTitle.setSingleLine(true);
        headerTitle.setEllipsize(TextUtils.TruncateAt.END);
        headerTitle.setIncludeFontPadding(false);
        headerLine.addView(headerTitle, new LayoutParams(0, -2, 1f));

        cyclePill = new TextView(activity);
        cyclePill.setTextSize(9.5f);
        cyclePill.setTypeface(Theme.mono());
        cyclePill.setSingleLine(true);
        cyclePill.setIncludeFontPadding(false);
        cyclePill.setPadding(dp(5), dp(1), dp(5), dp(1));
        LayoutParams pillLp = new LayoutParams(-2, -2);
        pillLp.leftMargin = dp(6);
        headerLine.addView(cyclePill, pillLp);

        statusPanel.addView(headerLine, new LayoutParams(-1, -2));

        statusDetail = new TextView(activity);
        statusDetail.setTextSize(11.5f);
        statusDetail.setTypeface(Theme.medium());
        statusDetail.setMaxLines(2);
        statusDetail.setEllipsize(TextUtils.TruncateAt.END);
        statusDetail.setIncludeFontPadding(false);
        statusDetail.setLineSpacing(dp(1), 1.05f);
        LayoutParams detLp = new LayoutParams(-1, -2);
        detLp.topMargin = dp(2);
        statusPanel.addView(statusDetail, detLp);

        catchDetailView = new TextView(activity);
        catchDetailView.setTextSize(10f);
        catchDetailView.setMaxLines(2);
        catchDetailView.setEllipsize(TextUtils.TruncateAt.END);
        catchDetailView.setIncludeFontPadding(false);
        catchDetailView.setLineSpacing(dp(0.5f), 1.02f);
        LayoutParams catchLp = new LayoutParams(-1, -2);
        catchLp.topMargin = dp(2);
        statusPanel.addView(catchDetailView, catchLp);

        topRow.addView(statusPanel, statusLp);

        collapseBtn = new GlyphButton(activity, GLYPH_COLLAPSE, dp(26), dp(26));
        collapseBtn.setContentDescription("Collapse Activity Manager bar");
        collapseBtn.setOnClickListener(v -> setExpanded(false));
        LayoutParams colLp = new LayoutParams(dp(26), dp(26));
        colLp.gravity = Gravity.TOP;
        topRow.addView(collapseBtn, colLp);

        expandedBox.addView(topRow, new LayoutParams(-1, -2));

        stripDivider = new View(activity);
        expandedBox.addView(stripDivider, new LayoutParams(-1, Math.max(1, dp(0.75f))));

        iconScroll = new HorizontalScrollView(activity);
        iconScroll.setHorizontalScrollBarEnabled(false);
        iconScroll.setOverScrollMode(OVER_SCROLL_NEVER);
        iconRow = new LinearLayout(activity);
        iconRow.setOrientation(HORIZONTAL);
        iconRow.setGravity(Gravity.CENTER_VERTICAL);
        iconRow.setPadding(dp(8), dp(5), dp(8), dp(6));
        iconScroll.addView(iconRow, new LayoutParams(-2, -2));
        expandedBox.addView(iconScroll, new LayoutParams(-1, -2));

        addView(expandedBox, new LayoutParams(-2, -2));
        setOnClickListener(v -> AutomationManagerDialog.show(activity));
    }

    /** Wires the shared OverlayDrag listener so the bar drags smoothly from header/buttons. */
    void attachDrag(OverlayDrag drag) {
        this.dragListener = drag;
        compactRow.setOnTouchListener(drag);
        compactRow.getChildAt(1).setOnTouchListener(drag);
        compactPlayBtn.setOnTouchListener(drag);
        statusPanel.setOnTouchListener(drag);
        playPauseBtn.setOnTouchListener(drag);
    }

    @Override protected void onMeasure(int widthMeasureSpec, int heightMeasureSpec) {
        int parentW = getParent() instanceof View ? ((View) getParent()).getWidth() : 0;
        if (parentW <= 0) parentW = getResources().getDisplayMetrics().widthPixels;
        int maxW = Math.max(dp(210), Math.min(dp(344), parentW - dp(24)));
        int clampedW = MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST);
        if (expandedBox.getVisibility() == VISIBLE) {
            super.onMeasure(clampedW, heightMeasureSpec);
            int minExpanded = Math.min(maxW, dp(256));
            if (getMeasuredWidth() < minExpanded) {
                super.onMeasure(MeasureSpec.makeMeasureSpec(minExpanded, MeasureSpec.EXACTLY), heightMeasureSpec);
            }
        } else {
            super.onMeasure(clampedW, heightMeasureSpec);
        }
    }

    void sync(boolean shown, OverlayDrag drag) {
        setVisibility(shown ? VISIBLE : GONE);
        if (!shown) return;

        boolean active = AutomationManager.active();
        boolean multiRunning = AutomationManagerMultiAccount.running();
        boolean visitInterrupted = AutomationManagerMultiAccount.awaitingResume();
        boolean paused = AutomationManager.pauseRequested() || visitInterrupted;
        boolean pendingResume = !active && !multiRunning && AutomationManager.resumePending();
        boolean expanded = AutomationManager.amBarExpanded();
        boolean dark = Theme.dark();
        boolean canSkip = AutomationManager.canSkip();
        boolean localTimeOn = Control.localTimeOverlay();
        boolean autoResumeOn = AutomationManager.autoResume();
        int scalePct = AutomationManager.amBarScale();
        int uiScalePct = Control.uiScalePercent();
        int combinedScaleKey = uiScalePct * 1000 + scalePct;

        if (drag != null && combinedScaleKey != appliedScale) {
            appliedScale = combinedScaleKey;
            drag.fitToBounds((uiScalePct / 100f) * (scalePct / 100f));
        }

        if (layoutInitialized && expanded != appliedExpanded && isLaidOut()) {
            TransitionManager.beginDelayedTransition(this);
        }
        layoutInitialized = true;
        appliedExpanded = expanded;
        compactRow.setVisibility(expanded ? GONE : VISIBLE);
        expandedBox.setVisibility(expanded ? VISIBLE : GONE);

        // Dynamic outer border + surface styling
        int look = (active ? 1 : 0) | (paused ? 2 : 0) | (dark ? 4 : 0)
            | (pendingResume ? 8 : 0) | (expanded ? 16 : 0) | (canSkip ? 32 : 0)
            | (localTimeOn ? 64 : 0) | (autoResumeOn ? 128 : 0) | (multiRunning ? 256 : 0)
            | (visitInterrupted ? 512 : 0);

        List<BarIcon> enabledIcons = AutomationManager.enabledBarIcons();
        String iconKey = buildIconKey(enabledIcons);
        if (!iconKey.equals(appliedIconKey)) {
            appliedIconKey = iconKey;
            rebuildIconStrip(enabledIcons);
            look = -1; // Force styling pass on new tiles
        }

        int surfaceColor = dark ? 0xE6141A1D : 0xF5FFFFFF;
        int strokeColor = paused || pendingResume ? AutomationDesign.amber()
            : active || multiRunning ? Theme.accent()
            : Theme.border();
        int dotColor = paused || pendingResume ? AutomationDesign.amber()
            : active || multiRunning ? AutomationDesign.success()
            : Theme.muted();

        if (appliedLook != look) {
            appliedLook = look;
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(surfaceColor);
            bg.setCornerRadius(dp(expanded ? 15 : 22));
            bg.setStroke(Math.max(1, dp(active || paused || pendingResume ? 1.25f : 1f)), strokeColor);
            setBackground(bg);

            // Compact pill
            compactPlayBtn.setGlyph(active && !paused ? GLYPH_PAUSE : GLYPH_PLAY);
            compactPlayBtn.setEnabled(active || !multiRunning || visitInterrupted);
            compactPlayBtn.setColors(
                paused || pendingResume ? AutomationDesign.amber() : Theme.accentFill(),
                active && dark && !paused ? 0xFF0A1F1B : Color.WHITE,
                true);
            compactRestartBtn.setVisibility(pendingResume ? VISIBLE : GONE);
            compactRestartBtn.setColors(dark ? 0xFF283238 : 0xFFE6ECEE, Theme.ink(), false);
            compactDot.setBackground(circle(dotColor));
            compactText.setTextColor(Theme.ink());
            compactExpandBtn.setColors(Color.TRANSPARENT, Theme.muted(), false);

            // Expanded controls
            GradientDrawable rail = new GradientDrawable();
            rail.setColor(dark ? 0xFF1E262A : 0xFFF2F5F6);
            rail.setCornerRadius(dp(11));
            rail.setStroke(Math.max(1, dp(0.75f)), Theme.border());
            controlRail.setBackground(rail);

            playPauseBtn.setGlyph(active && !paused ? GLYPH_PAUSE : GLYPH_PLAY);
            playPauseBtn.setEnabled(active || !multiRunning || visitInterrupted);
            playPauseBtn.setColors(
                paused || pendingResume ? AutomationDesign.amber() : Theme.accentFill(),
                active && dark && !paused ? 0xFF0A1F1B : Color.WHITE,
                true);
            restartBtn.setVisibility(pendingResume ? VISIBLE : GONE);
            restartBtn.setColors(dark ? 0xFF283238 : 0xFFE6ECEE, Theme.ink(), false);
            skipBtn.setVisibility(active ? VISIBLE : GONE);
            skipBtn.setEnabled(canSkip);
            skipBtn.setAlpha(canSkip ? 1f : 0.35f);
            skipBtn.setColors(dark ? 0xFF283238 : 0xFFE6ECEE, Theme.ink(), false);
            stopBtn.setVisibility(active || multiRunning ? VISIBLE : GONE);
            stopBtn.setContentDescription(multiRunning ? "Stop Multi-Account" : "Stop Automation Manager");
            stopBtn.setColors(dark ? 0xFF3A1F22 : 0xFFFCE8E6, AutomationDesign.danger(), false);

            statusDot.setBackground(circle(dotColor));
            headerTitle.setTextColor(Theme.muted());
            statusDetail.setTextColor(Theme.ink());
            catchDetailView.setTextColor(Theme.muted());
            collapseBtn.setColors(Color.TRANSPARENT, Theme.muted(), false);

            int pillText = paused || pendingResume ? AutomationDesign.amber()
                : active ? AutomationDesign.teal()
                : Theme.muted();
            int pillBg = paused || pendingResume ? AutomationDesign.amberSoft()
                : active ? AutomationDesign.tealSoft()
                : (dark ? 0xFF21292E : 0xFFEEF1F2);
            int pillStroke = paused || pendingResume ? AutomationDesign.amberStroke()
                : active ? AutomationDesign.tealSoftStroke()
                : Theme.border();
            GradientDrawable pillDraw = new GradientDrawable();
            pillDraw.setColor(pillBg);
            pillDraw.setCornerRadius(dp(999));
            pillDraw.setStroke(Math.max(1, dp(0.75f)), pillStroke);
            cyclePill.setTextColor(pillText);
            cyclePill.setBackground(pillDraw);

            stripDivider.setBackgroundColor(Theme.border());
            styleIconTiles(localTimeOn, autoResumeOn, pendingResume);
        }

        // Dynamic live text updates
        String cycleLabel = AutomationManager.liveCycleLabel();
        String resumeStep = pendingResume ? AutomationManager.resumeStepLabel() : "";
        boolean automaticResume = pendingResume && AutomationManager.autoResumePending();
        String badge = paused ? "PAUSED"
            : pendingResume ? "RESUME"
            : multiRunning && !active ? "RUN"
            : !active ? "IDLE"
            : cycleLabel.isEmpty() ? "RUN" : cycleLabel;
        String detail = multiRunning ? AutomationManagerMultiAccount.status()
            : active ? AutomationManager.liveActivityDetail()
            : pendingResume ? (!resumeStep.isEmpty()
                ? resumeStep
                : (automaticResume
                    ? "Waiting to resume previous task…"
                    : "Interrupted · tap play to resume"))
            : AutomationManager.liveAction();
        if (detail == null || detail.isEmpty()) {
            detail = active ? "Starting…" : "Ready · tap play to start";
        }
        String catchInfo = active ? catchDetail(paused) : "";

        setTextIfChanged(headerTitle, pendingResume
            ? (automaticResume ? "Auto-resume" : "Resume ready")
            : "Activity Manager");
        setTextIfChanged(cyclePill, badge);
        setTextIfChanged(statusDetail, detail);
        setTextIfChanged(catchDetailView, catchInfo);
        catchDetailView.setVisibility(catchInfo.isEmpty() ? GONE : VISIBLE);

        String compactSummary = active || multiRunning ? detail
            : pendingResume ? (!resumeStep.isEmpty() ? "Resume · " + resumeStep : "Resume…")
            : "AM · Ready";
        setTextIfChanged(compactText, compactSummary);

        String playDesc = paused ? "Resume Automation Manager"
            : pendingResume ? ("Resume Automation Manager" + (resumeStep.isEmpty() ? "" : " (" + resumeStep + ")"))
            : active ? "Pause Automation Manager" : "Start Automation Manager";
        setDescIfChanged(playPauseBtn, playDesc);
        setDescIfChanged(compactPlayBtn, playDesc);
        setDescIfChanged(statusPanel, "Open Automation Manager. " + detail
            + (catchInfo.isEmpty() ? "" : ". " + catchInfo));

        boolean hasStrip = AutomationManager.amBarShowShortcuts() && !enabledIcons.isEmpty();
        stripDivider.setVisibility(hasStrip ? VISIBLE : GONE);
        iconScroll.setVisibility(hasStrip ? VISIBLE : GONE);
    }

    private void rebuildIconStrip(List<BarIcon> icons) {
        iconRow.removeAllViews();
        iconTiles.clear();
        for (int i = 0; i < icons.size(); i++) {
            final BarIcon icon = icons.get(i);
            IconTile tile = new IconTile(activity, icon);
            LayoutParams lp = new LayoutParams(dp(40), dp(34));
            if (i > 0) lp.leftMargin = dp(5);
            iconRow.addView(tile, lp);
            iconTiles.add(tile);
        }
    }

    private void styleIconTiles(boolean localTimeOn, boolean autoResumeOn, boolean pendingResume) {
        for (IconTile tile : iconTiles) {
            boolean active = false;
            boolean amber = false;
            if (tile.icon == BarIcon.LOCAL_TIME) active = localTimeOn;
            else if (tile.icon == BarIcon.AUTO_RESUME) {
                active = autoResumeOn;
                amber = pendingResume;
            }
            tile.applyState(active, amber);
        }
    }

    private void togglePlayPause() {
        if (AutomationManager.active()) {
            AutomationManager.togglePause();
        } else if (AutomationManagerMultiAccount.awaitingResume()) {
            AutomationManagerMultiAccount.resumeCurrentVisit();
        } else if (!AutomationManagerMultiAccount.running()
                && !AutomationManagerDialog.startMultiAccountIfEnabled(activity)) {
            Control.leaseMapPoi();
            if (AutomationManager.resumePending()) {
                AutomationManager.resumePlan(ManagerPois.current().points);
            } else {
                AutomationManager.setPresetEnabled(true, ManagerPois.current().points);
            }
        }
        onRefresh.run();
    }

    private void startOverFromBeginning() {
        if (!AutomationManagerMultiAccount.running()
                && !AutomationManagerDialog.startMultiAccountIfEnabled(activity)) {
            Control.leaseMapPoi();
            AutomationManager.startOver(ManagerPois.current().points);
        }
        onRefresh.run();
    }

    private void setExpanded(boolean expanded) {
        AutomationManager.setAmBarExpanded(expanded);
        onRefresh.run();
    }

    private void handleIconClick(View anchor, BarIcon icon) {
        switch (icon) {
            case AM_SETTINGS:
                AutomationManagerDialog.show(activity);
                break;
            case SETTINGS:
                Control.openSettings();
                break;
            case OVERLAY:
                Control.confirmHideOverlays();
                break;
            case AMOLED:
                openAmoledAction();
                break;
            case LOCAL_TIME:
                boolean nextTime = !Control.localTimeOverlay();
                Control.setLocalTimeOverlay(nextTime);
                Toast.makeText(activity, nextTime ? "Local time shown" : "Local time hidden",
                    Toast.LENGTH_SHORT).show();
                onRefresh.run();
                break;
            case PRESET:
                openPresetMenu(anchor);
                break;
            case AUTO_RESUME:
                boolean nextResume = !AutomationManager.autoResume();
                AutomationManager.setAutoResume(nextResume);
                Toast.makeText(activity,
                    nextResume ? "Auto-resume previous task: ON" : "Auto-resume previous task: OFF",
                    Toast.LENGTH_SHORT).show();
                onRefresh.run();
                break;
        }
    }

    private void openAmoledAction() {
        int mode = AutomationManager.amBarAmoledMode();
        if (mode == AutomationManagerPreferences.AM_BAR_AMOLED_MINIMAL) {
            AodArchive.chooseManually();
            Control.setPowerMode(1);
            onRefresh.run();
            return;
        }
        if (mode == AutomationManagerPreferences.AM_BAR_AMOLED_MAP) {
            AodArchive.chooseManually();
            Control.setPowerMode(2);
            onRefresh.run();
            return;
        }
        String[] choices = {"AMOLED · Minimal", "AMOLED · Detailed 2D map"};
        AlertDialog dlg = Theme.builder(Theme.wrap(activity))
            .setTitle("Open AMOLED mode")
            .setItems(choices, (d, which) -> {
                AodArchive.chooseManually();
                Control.setPowerMode(which == 1 ? 2 : 1);
                onRefresh.run();
            })
            .setNegativeButton("Cancel", null)
            .create();
        DialogLifecycle.bind(activity, dlg, () -> {});
        dlg.setOnShowListener(d -> Theme.chrome(dlg));
        dlg.show();
    }

    private void openPresetMenu(View anchor) {
        Context ui = Theme.wrap(activity);
        ManagerPresets presets = new ManagerPresets(ui);
        presets.openMenu(anchor, onRefresh);
    }

    private String catchDetail(boolean paused) {
        int catchM = AutomationManager.effectiveAutoAreaCatchRadiusM();
        int spinM = AutomationManager.effectiveAutoAreaSpinRadiusM();
        String ranges = (AutomationManager.batchCatchActive() ? "Batch " : "Smart ")
            + (catchM <= 0 ? "off" : AutomationManager.randomizeCatchAttempt()
                ? AutomationManagerPreferences.formatAttemptRadius(catchM) : catchM + " m")
            + " · Spin "
            + (spinM <= 0 ? "off" : AutomationManager.randomizeSpinAttempt()
                ? AutomationManagerPreferences.formatAttemptRadius(spinM) : spinM + " m");
        String reason;
        if (paused) reason = "Plan paused";
        else if (AutomationManager.cooldownPaused()) reason = "Paused · cooldown";
        else if (!Control.vgpEnabled()) {
            if (AutomationManager.active() && AutomationManager.catchLaneHeld() && AutomationManager.spinLaneHeld()) {
                String held = AutomationManager.catchHeldStatus(Control.vgpOptionsSetting());
                reason = held.isEmpty() ? "Autopilot off" : held;
            } else if (AutomationManager.active() && AutomationManager.prioritizeCatchActive() && catchM <= 0) {
                reason = "Bag full · catch paused";
            } else {
                reason = "Autopilot off";
            }
        }
        else if (!Control.vgpMapVisible()) reason = "Waiting for map";
        else if (AutomationManager.autoAreaCatchSuspended()) reason = "Catch paused · Shiny Scanner";
        else {
            int lanes = Control.vgpRunningLanes() & 3;
            String feedback = AutomationManager.batchCatchActive() ? Control.mapCatchLabel() : "";
            if (!feedback.isEmpty()) reason = feedback;
            else if (lanes == 0 && (catchM > 0 || spinM > 0)) reason = "Waiting · " + Control.vgpStatus();
            else if (catchM > 0 && (lanes & 1) == 0) reason = "Catch lane paused";
            else if (AutomationManager.prioritizeCatchActive() && (lanes & 1) != 0 && (lanes & 2) == 0)
                reason = "Bag full · catch only";
            else if (spinM > 0 && (lanes & 2) == 0) reason = "Spin lane paused";
            else reason = Control.vgpStatus()
                .replace("Nearby Pokemon outside catch range", "Pokémon out of range")
                .replace("Watching nearby Pokemon and PokeStops", "Waiting for targets");
        }
        return ranges + " · " + reason;
    }

    private static String buildIconKey(List<BarIcon> icons) {
        StringBuilder sb = new StringBuilder();
        for (BarIcon icon : icons) {
            if (sb.length() > 0) sb.append(',');
            sb.append(icon.id);
        }
        return sb.toString();
    }

    private static int glyphFor(BarIcon icon) {
        switch (icon) {
            case AM_SETTINGS: return GLYPH_AM_SETTINGS;
            case SETTINGS: return GLYPH_SETTINGS;
            case OVERLAY: return GLYPH_OVERLAY;
            case AMOLED: return GLYPH_AMOLED;
            case LOCAL_TIME: return GLYPH_LOCAL_TIME;
            case PRESET: return GLYPH_PRESET;
            case AUTO_RESUME: return GLYPH_AUTO_RESUME;
            default: return GLYPH_SETTINGS;
        }
    }

    private final class IconTile extends ViewGroup {
        final BarIcon icon;
        private final GlyphView glyph;
        private final View badgeDot;

        IconTile(Context c, BarIcon icon) {
            super(c);
            this.icon = icon;
            setClickable(true);
            setFocusable(true);
            setContentDescription(icon.label);
            setAccessibilityDelegate(buttonRole());
            glyph = new GlyphView(c, glyphFor(icon));
            addView(glyph);
            badgeDot = new View(c);
            badgeDot.setVisibility(GONE);
            addView(badgeDot);
            setOnClickListener(v -> handleIconClick(v, icon));
            setOnLongClickListener(v -> {
                String state = "";
                if (icon == BarIcon.LOCAL_TIME) state = Control.localTimeOverlay() ? " (ON)" : " (OFF)";
                else if (icon == BarIcon.AUTO_RESUME) state = AutomationManager.autoResume() ? " (ON)" : " (OFF)";
                else if (icon == BarIcon.AMOLED) {
                    state = " (" + AutomationManagerPreferences.formatAmBarAmoledMode(
                        AutomationManager.amBarAmoledMode()) + ")";
                }
                Toast.makeText(activity, icon.label + state, Toast.LENGTH_SHORT).show();
                return true;
            });
            applyState(false, false);
        }

        void applyState(boolean active, boolean amber) {
            boolean dark = Theme.dark();
            int fill = amber ? AutomationDesign.amberSoft()
                : active ? AutomationDesign.tealSoft()
                : (dark ? 0xFF1E262A : 0xFFF2F5F6);
            int stroke = amber ? AutomationDesign.amberStroke()
                : active ? AutomationDesign.tealSoftStroke()
                : Theme.border();
            int fg = amber ? AutomationDesign.amber()
                : active ? AutomationDesign.teal()
                : Theme.ink();
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(fill);
            bg.setCornerRadius(dp(9));
            bg.setStroke(Math.max(1, dp(0.75f)), stroke);
            setBackground(SettingsUi.ripple(bg));
            glyph.setTint(fg);
            if (active || amber) {
                badgeDot.setBackground(circle(amber ? AutomationDesign.amber() : AutomationDesign.teal()));
                badgeDot.setVisibility(VISIBLE);
            } else {
                badgeDot.setVisibility(GONE);
            }
        }

        @Override protected void onMeasure(int wSpec, int hSpec) {
            int w = MeasureSpec.getSize(wSpec);
            int h = MeasureSpec.getSize(hSpec);
            int gSize = Math.min(w, h) - dp(14);
            if (gSize < dp(16)) gSize = dp(16);
            glyph.measure(MeasureSpec.makeMeasureSpec(gSize, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(gSize, MeasureSpec.EXACTLY));
            int dSize = dp(5);
            badgeDot.measure(MeasureSpec.makeMeasureSpec(dSize, MeasureSpec.EXACTLY),
                MeasureSpec.makeMeasureSpec(dSize, MeasureSpec.EXACTLY));
            setMeasuredDimension(w, h);
        }

        @Override protected void onLayout(boolean changed, int l, int t, int r, int b) {
            int w = r - l, h = b - t;
            int gw = glyph.getMeasuredWidth(), gh = glyph.getMeasuredHeight();
            glyph.layout((w - gw) / 2, (h - gh) / 2, (w + gw) / 2, (h + gh) / 2);
            int dw = badgeDot.getMeasuredWidth();
            badgeDot.layout(w - dw - dp(4), dp(4), w - dp(4), dp(4) + dw);
        }
    }

    /** Custom-drawn crisp vector glyph button with ripple and optional filled circle background. */
    private final class GlyphButton extends View {
        private final GlyphView inner;
        private int fill = Color.TRANSPARENT;
        private int fg = Color.WHITE;
        private boolean circleFill;

        GlyphButton(Context c, int glyph, int w, int h) {
            super(c);
            setClickable(true);
            setFocusable(true);
            setAccessibilityDelegate(buttonRole());
            inner = new GlyphView(c, glyph);
            inner.layout(0, 0, w, h);
            setColors(Color.TRANSPARENT, Theme.ink(), false);
        }

        void setGlyph(int glyph) {
            inner.setGlyph(glyph);
            invalidate();
        }

        void setColors(int fill, int fg, boolean circleFill) {
            this.fill = fill;
            this.fg = fg;
            this.circleFill = circleFill;
            inner.setTint(fg);
            GradientDrawable bg = new GradientDrawable();
            bg.setColor(fill);
            bg.setCornerRadius(dp(circleFill ? 999 : 9));
            setBackground(SettingsUi.ripple(bg));
            invalidate();
        }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            float size = Math.min(getWidth(), getHeight()) * (circleFill ? 0.48f : 0.56f);
            float left = (getWidth() - size) / 2f;
            float top = (getHeight() - size) / 2f;
            canvas.save();
            canvas.translate(left, top);
            inner.drawAt(canvas, size, size);
            canvas.restore();
        }
    }

    /** Shared pure-canvas vector glyphs matching the AM bar and Global Settings preview rows. */
    static final class GlyphView extends View {
        private int glyph;
        private int tint = Color.WHITE;
        private final Paint paint = new Paint(Paint.ANTI_ALIAS_FLAG);
        private final Path path = new Path();
        private final RectF rect = new RectF();

        GlyphView(Context c, int glyph) {
            super(c);
            this.glyph = glyph;
            setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        }

        void setGlyph(int glyph) { this.glyph = glyph; invalidate(); }
        void setTint(int tint) { this.tint = tint; invalidate(); }

        static int glyphForIcon(BarIcon icon) { return glyphFor(icon); }

        @Override protected void onDraw(Canvas canvas) {
            super.onDraw(canvas);
            drawAt(canvas, getWidth(), getHeight());
        }

        void drawAt(Canvas canvas, float w, float h) {
            float s = Math.min(w, h);
            float cx = w / 2f, cy = h / 2f;
            float r = s * 0.38f;
            float sw = Math.max(1.4f, s * 0.095f);

            paint.setColor(tint);
            paint.setStrokeWidth(sw);
            paint.setStrokeCap(Paint.Cap.ROUND);
            paint.setStrokeJoin(Paint.Join.ROUND);

            switch (glyph) {
                case GLYPH_PLAY:
                    paint.setStyle(Paint.Style.FILL);
                    path.reset();
                    path.moveTo(cx - r * 0.65f, cy - r * 0.85f);
                    path.lineTo(cx + r * 0.95f, cy);
                    path.lineTo(cx - r * 0.65f, cy + r * 0.85f);
                    path.close();
                    canvas.drawPath(path, paint);
                    break;
                case GLYPH_PAUSE:
                    paint.setStyle(Paint.Style.FILL);
                    rect.set(cx - r * 0.72f, cy - r * 0.82f, cx - r * 0.22f, cy + r * 0.82f);
                    canvas.drawRoundRect(rect, sw * 0.5f, sw * 0.5f, paint);
                    rect.set(cx + r * 0.22f, cy - r * 0.82f, cx + r * 0.72f, cy + r * 0.82f);
                    canvas.drawRoundRect(rect, sw * 0.5f, sw * 0.5f, paint);
                    break;
                case GLYPH_SKIP:
                    paint.setStyle(Paint.Style.FILL);
                    path.reset();
                    path.moveTo(cx - r * 0.85f, cy - r * 0.72f);
                    path.lineTo(cx + r * 0.28f, cy);
                    path.lineTo(cx - r * 0.85f, cy + r * 0.72f);
                    path.close();
                    canvas.drawPath(path, paint);
                    rect.set(cx + r * 0.42f, cy - r * 0.72f, cx + r * 0.82f, cy + r * 0.72f);
                    canvas.drawRoundRect(rect, sw * 0.4f, sw * 0.4f, paint);
                    break;
                case GLYPH_STOP:
                    paint.setStyle(Paint.Style.FILL);
                    rect.set(cx - r * 0.68f, cy - r * 0.68f, cx + r * 0.68f, cy + r * 0.68f);
                    canvas.drawRoundRect(rect, sw * 0.9f, sw * 0.9f, paint);
                    break;
                case GLYPH_EXPAND:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx - r * 0.75f, cy - r * 0.28f);
                    path.lineTo(cx, cy + r * 0.45f);
                    path.lineTo(cx + r * 0.75f, cy - r * 0.28f);
                    canvas.drawPath(path, paint);
                    break;
                case GLYPH_COLLAPSE:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx - r * 0.75f, cy + r * 0.28f);
                    path.lineTo(cx, cy - r * 0.45f);
                    path.lineTo(cx + r * 0.75f, cy + r * 0.28f);
                    canvas.drawPath(path, paint);
                    break;
                case GLYPH_AM_SETTINGS:
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawLine(cx - r, cy - r * 0.55f, cx + r, cy - r * 0.55f, paint);
                    canvas.drawLine(cx - r, cy, cx + r, cy, paint);
                    canvas.drawLine(cx - r, cy + r * 0.55f, cx + r, cy + r * 0.55f, paint);
                    paint.setStyle(Paint.Style.FILL);
                    canvas.drawCircle(cx - r * 0.35f, cy - r * 0.55f, sw * 1.15f, paint);
                    canvas.drawCircle(cx + r * 0.4f, cy, sw * 1.15f, paint);
                    canvas.drawCircle(cx - r * 0.1f, cy + r * 0.55f, sw * 1.15f, paint);
                    break;
                case GLYPH_SETTINGS:
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawCircle(cx, cy, r * 0.46f, paint);
                    for (int i = 0; i < 8; i++) {
                        double a = i * Math.PI / 4.0;
                        float x1 = cx + (float) Math.cos(a) * r * 0.65f;
                        float y1 = cy + (float) Math.sin(a) * r * 0.65f;
                        float x2 = cx + (float) Math.cos(a) * r * 0.98f;
                        float y2 = cy + (float) Math.sin(a) * r * 0.98f;
                        canvas.drawLine(x1, y1, x2, y2, paint);
                    }
                    break;
                case GLYPH_OVERLAY:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx - r, cy);
                    path.quadTo(cx, cy - r * 0.9f, cx + r, cy);
                    path.quadTo(cx, cy + r * 0.9f, cx - r, cy);
                    canvas.drawPath(path, paint);
                    canvas.drawCircle(cx, cy, r * 0.25f, paint);
                    canvas.drawLine(cx - r * 0.85f, cy - r * 0.78f, cx + r * 0.85f, cy + r * 0.78f, paint);
                    break;
                case GLYPH_AMOLED:
                    paint.setStyle(Paint.Style.FILL);
                    path.reset();
                    path.addCircle(cx, cy, r * 0.88f, Path.Direction.CW);
                    Path cut = new Path();
                    cut.addCircle(cx + r * 0.36f, cy - r * 0.26f, r * 0.72f, Path.Direction.CW);
                    path.op(cut, Path.Op.DIFFERENCE);
                    canvas.drawPath(path, paint);
                    break;
                case GLYPH_LOCAL_TIME:
                    paint.setStyle(Paint.Style.STROKE);
                    canvas.drawCircle(cx, cy, r * 0.88f, paint);
                    canvas.drawLine(cx, cy, cx, cy - r * 0.48f, paint);
                    canvas.drawLine(cx, cy, cx + r * 0.38f, cy + r * 0.18f, paint);
                    break;
                case GLYPH_PRESET:
                    paint.setStyle(Paint.Style.STROKE);
                    path.reset();
                    path.moveTo(cx, cy - r * 0.8f);
                    path.lineTo(cx + r * 0.9f, cy - r * 0.3f);
                    path.lineTo(cx, cy + r * 0.2f);
                    path.lineTo(cx - r * 0.9f, cy - r * 0.3f);
                    path.close();
                    canvas.drawPath(path, paint);
                    path.reset();
                    path.moveTo(cx - r * 0.9f, cy + r * 0.22f);
                    path.lineTo(cx, cy + r * 0.72f);
                    path.lineTo(cx + r * 0.9f, cy + r * 0.22f);
                    canvas.drawPath(path, paint);
                    break;
                case GLYPH_AUTO_RESUME:
                    paint.setStyle(Paint.Style.STROKE);
                    rect.set(cx - r * 0.82f, cy - r * 0.82f, cx + r * 0.82f, cy + r * 0.82f);
                    canvas.drawArc(rect, -55, 290, false, paint);
                    float ax = cx + (float) Math.cos(Math.toRadians(-55)) * r * 0.82f;
                    float ay = cy + (float) Math.sin(Math.toRadians(-55)) * r * 0.82f;
                    path.reset();
                    path.moveTo(ax - r * 0.32f, ay - r * 0.12f);
                    path.lineTo(ax + r * 0.08f, ay + r * 0.1f);
                    path.lineTo(ax - r * 0.04f, ay - r * 0.36f);
                    canvas.drawPath(path, paint);
                    break;
            }
        }
    }

    private View dotView(int size) {
        View v = new View(activity);
        v.setBackground(circle(Theme.muted()));
        v.setImportantForAccessibility(IMPORTANT_FOR_ACCESSIBILITY_NO);
        return v;
    }

    private GradientDrawable circle(int color) {
        GradientDrawable d = new GradientDrawable();
        d.setShape(GradientDrawable.OVAL);
        d.setColor(color);
        return d;
    }

    private View.AccessibilityDelegate buttonRole() {
        return new View.AccessibilityDelegate() {
            @Override public void onInitializeAccessibilityNodeInfo(View host,
                    android.view.accessibility.AccessibilityNodeInfo info) {
                super.onInitializeAccessibilityNodeInfo(host, info);
                info.setClassName(Button.class.getName());
            }
        };
    }

    private static void setTextIfChanged(TextView view, CharSequence value) {
        if (!TextUtils.equals(view.getText(), value)) view.setText(value);
    }

    private static void setDescIfChanged(View view, CharSequence value) {
        if (!TextUtils.equals(view.getContentDescription(), value)) view.setContentDescription(value);
    }

    private int dp(float v) { return Theme.dp(activity, v); }
}
