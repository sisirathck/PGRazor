package dev.pgrazor;

import android.app.Activity;
import android.app.Dialog;
import android.graphics.Color;
import android.graphics.Canvas;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.text.format.DateFormat;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.view.Window;
import android.widget.Button;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * Full-bleed pure-black AMOLED blackout overlay with an Always-On-Display-style clock, date, live
 * current-session stats measured since activating the matte black screen, and an explicit
 * "Return to game" button. Keeps the underlying game resumed at system brightness while lowering
 * native render scale ({@link Control#batteryConfig()}) to reduce heat while charging.
 */
final class ScreenBlankOverlay {
    private static final long REFRESH_MS = 1_000L;
    private static final long STOCK_STALE_SECONDS = 12;

    private final Activity activity;
    private final Runnable onReturn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerMapView map;
    private BattlePanel battlePanel;
    private TextView catchNotice,clocks,secondClock,managerInfo;
    private View dashboardView, pureBlackOverlay, pureBlackControls;
    private TextView pureBlackDate, pureBlackTime;
    private TextView pureBlackRotation;
    private boolean pureBlack;
    private long pureBlackClockMinute=Long.MIN_VALUE;
    private final Runnable hidePureBlackControls = () -> {
        if (pureBlackControls != null) {
            pureBlackControls.animate().alpha(0f).setDuration(220L)
                .withEndAction(() -> {
                    if (pureBlackControls != null) pureBlackControls.setVisibility(View.GONE);
                }).start();
        }
    };
    private LinearLayout activeBoosts;
    private final TextView[] boostTimer=new TextView[4];
    private final TextView[] boostName=new TextView[4],boostState=new TextView[4];
    private final Button[] useBoost=new Button[4];
    private TextView recent;
    private LinearLayout planActivity, activityRows, currentActivityCard;
    private TextView pendingMetric, retryMetric, activityCycle, currentActivityTitle, currentActivityMeta;
    private TextView activityAccounts;
    private View shinyCard, sniperBox, sniperDot, sniperDivider;
    private TextView sniperStep, sniperToggle, sniperScope, shinyNote;
    private boolean sniperCumulative;
    private final TextView[] sniperNumbers=new TextView[5];
    private final TextView[] shinyStats=new TextView[8];
    private TextView defenderCount,defenderCoins;
    private LinearLayout defenderRows;
    private TextView modeValue,catchValue,spinValue,skippedValue,bagValue;
    private TextView freeSpace,breakValue,estimateValue;
    private final TextView[] ballValues=new TextView[3];
    private LinearLayout bagItemsContainer;
    private String lastBagItemsKey="";
    private LinearLayout actionControls;
    private final Runnable openSettings;
    private boolean inSettings,deviceFirst;
    private TextView sessionTitle,travel;
    private Button resumeWalk;
    private Button pauseAction,skipAction,stopAction;
    void returnFromSettings(){
        if(!inSettings)return;
        inSettings=false;
        for(Runnable update:layoutUpdates)update.run();
        if(!Control.screenBlankActive()||closed||dialog==null||activity.isDestroyed()||activity.isFinishing())return;
        if(renderedMode!=Control.powerMode()||pureBlack!=Control.pureBlackAod()){
            closeHistoryPages();
            renderMode(dashboardHost);
        }
        dialog.show();
        ProximityPocketMode.hideSystemBars(dialog.getWindow());
        updateDisplayAndSchedule();
    }

    private Dialog dialog;
    private LinearLayout content;
    private TextView sessionAccountLabel, sessionVal, xpVal, dustVal, caughtVal, stopsVal, kmVal;
    private TextView spinCount, slotLabel, countdown, slotTime, cycle, action, planned, completed, pilot, restart;
    private TextView levelTitle, levelNumbers, xpGain;
    private XpBar levelBar;
    private long previousXp=-1, gain, gainUntil;
    private String xpAccount="";
    private static final int MINT = 0xFF4FAE94, SOFT = 0xFF81878C, WHITE = 0xFFB4B9BE, GOLD = 0xFFF0BE3C;
    private boolean closed;
    private boolean showing;

    private long sessionActivatedAtMs;

    private double[] baselineValues;


    private final Runnable refreshTick = this::updateDisplayAndSchedule;

    ScreenBlankOverlay(Activity activity, Runnable onReturn, Runnable openSettings) {
        this.openSettings=openSettings;
        this.activity = activity;
        this.onReturn = onReturn;
    }

    void sync(boolean active) {
        if (closed || !active) {
            dismiss();
            return;
        }
        if (!showing) {
            show();
        }
    }

    boolean coversGame() { return showing && !inSettings; }

    void close() {
        if (closed) return;
        closed = true;
        dismiss();
    }

    private String sessionAccount;
    private AutomationManager.DashboardSession run, returnedFromRun;
    private boolean freshSession, detachedBaseline;
    private FrameLayout dashboardHost;
    private int renderedMode;
    private void captureBaseline(long nowMs) {
        sessionAccount=AccountProfiles.currentId();
        run=AutomationManager.dashboardSession();
        boolean sameAccount=run!=null && sessionAccount.equals(run.account);
        boolean reset=freshSession && run==returnedFromRun;
        freshSession=false;
        returnedFromRun=null;
        detachedBaseline=reset && sameAccount;
        AodArchive.Run live=(sameAccount||reset)?null:AodArchive.liveStandalone(sessionAccount);
        sessionActivatedAtMs=(sameAccount&&!reset)?run.started:(live!=null?live.start:nowMs);
        baselineValues=(sameAccount&&!reset&&run.baseline!=null)?run.baseline
            :(live!=null?live.baseline:SessionStats.snapshotLatest());
        sessionCatchTotal=0;
        if(reset||(!sameAccount&&live==null)){
            Control.aodCatches.reset();
            AodArchive.begin(nowMs,sameAccount,baselineValues);
        }
        Control.aodBoosts.reset();
    }

    private void show() {
        if (closed || activity.isFinishing() || activity.isDestroyed()) return;
        dismiss();

        if(run==null || run!=AutomationManager.dashboardSession() || !AccountProfiles.currentId().equals(sessionAccount))
            captureBaseline(System.currentTimeMillis());

        Dialog d = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);

        FrameLayout host = new FrameLayout(activity);
        host.setBackgroundColor(Color.BLACK);
        d.setContentView(host, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Window window = d.getWindow();
        if (window != null) {
            window.addFlags(android.view.WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
            followSystemBrightness();
        }

        this.dialog = d;
        this.showing = true;
        renderMode(host);
        d.show();
        if (window != null) {
            ProximityPocketMode.hideSystemBars(window);
        }
    }

    // The opaque host stays attached for the entire AOD session.
    // Use the actual window as a lower bound for text scale on low-density displays.
    // Standard phone density and the user's larger font settings are preserved.
    private float dashboardDensity;
    private boolean compact;
    private void size(TextView label,float sp){
        android.util.DisplayMetrics dm=activity.getResources().getDisplayMetrics();
        label.setTextSize(android.util.TypedValue.COMPLEX_UNIT_PX,sp*dashboardDensity*dm.scaledDensity/dm.density);
    }
    private final java.util.List<Runnable> layoutUpdates=new java.util.ArrayList<>();
    private void renderMode(FrameLayout host) {
        clearPureBlack();
        resumeWalk=null;
        layoutUpdates.clear();
        android.util.DisplayMetrics metrics=activity.getResources().getDisplayMetrics();
        int width=host.getWidth()>0?host.getWidth():metrics.widthPixels;
        int height=host.getHeight()>0?host.getHeight():metrics.heightPixels;
        dashboardDensity=Math.max(metrics.density,Math.min(width/392f,height/710f));
        compact=width<dp(365)||height<dp(720);
        battlePanel = null;
        map = null;

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(Color.BLACK);
        root.setClickable(true);
        root.setFocusable(true);
        root.setContentDescription("Matte black screen active; tap Return to game to exit.");

        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
        dashboardHost=host;
        renderedMode=Control.powerMode();
        boolean split=renderedMode==2;
        int pad=dp(compact?10:14);
        center.setPadding(pad,pad,pad,pad);
        LinearLayout stack=new LinearLayout(activity);
        stack.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams stackParams=new FrameLayout.LayoutParams(-1,-1);
        stackParams.topMargin=dp(60);
        root.addView(stack,stackParams);
        LinearLayout tools=new LinearLayout(activity);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams toolsParams=new FrameLayout.LayoutParams(-2,dp(60),Gravity.TOP|Gravity.END);
        toolsParams.rightMargin=dp(8);
        root.addView(tools,toolsParams);
        catchNotice=new TextView(activity);
        catchNotice.setGravity(Gravity.CENTER_VERTICAL);
        catchNotice.setTextColor(MINT);
        catchNotice.setTypeface(Theme.medium());
        size(catchNotice,12);
        catchNotice.setSingleLine(true);
        catchNotice.setEllipsize(android.text.TextUtils.TruncateAt.END);
        catchNotice.setText("Last catch · —");
        LinearLayout clockRow=new LinearLayout(activity);
        clockRow.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams clockParams=new FrameLayout.LayoutParams(-1,dp(60),Gravity.TOP|Gravity.START);
        clockParams.setMarginStart(dp(16));clockParams.setMarginEnd(dp(232));
        root.addView(clockRow,clockParams);
        clocks=clockCell(clockRow,0xffd4d8dc);
        clocks.setTypeface(Typeface.create("sans-serif-light",0));
        clocks.setAutoSizeTextTypeUniformWithConfiguration(dp(12),dp(31),1,0);
        secondClock=clockCell(clockRow,SOFT);
        clockRow.setFocusable(true);
        clockRow.setOnClickListener(v->{deviceFirst=!deviceFirst;updateDisplayAndSchedule();});
        View gear=new AodIcon(activity,AodIcon.Symbol.SETTINGS,"Open PGRazor settings");
        gear.setOnClickListener(v->{
            if(dialog==null||inSettings)return;
            inSettings=true;
            handler.removeCallbacks(refreshTick);
            dialog.hide();
            openSettings.run();
        });
        View switchView=new AodIcon(activity,split?AodIcon.Symbol.DASHBOARD:AodIcon.Symbol.MAP,
                split?"Show matte black dashboard":"Show detailed map");
        switchView.setOnClickListener(v->switchMode(host,split?1:2));
        View batteryIcon=new AodIcon(activity,AodIcon.Symbol.BATTERY,"Pure black clock screen");
        batteryIcon.setOnClickListener(v->{
            Control.setPureBlackAod(true);
            showPureBlack();
        });
        View historyIcon=new AodIcon(activity,AodIcon.Symbol.HISTORY,"Saved session history");
        historyIcon.setOnClickListener(v->openArchive(root));
        FrameLayout managerIcon=new FrameLayout(activity);
        managerIcon.setContentDescription("Open Automation Manager");
        managerIcon.setFocusable(true);
        managerIcon.setBackground(new android.graphics.drawable.RippleDrawable(
            android.content.res.ColorStateList.valueOf(0x335ed6ae),null,Theme.shape(activity,0xffffffff,0,24)));
        MenuIcon managerGlyph=new MenuIcon(activity,MenuIcon.AUTOMATION);
        managerGlyph.accent=true;
        managerIcon.addView(managerGlyph,new FrameLayout.LayoutParams(dp(22),dp(22),Gravity.CENTER));
        managerIcon.setOnClickListener(v->AutomationManagerDialog.show(activity));
        tools.addView(batteryIcon,new LinearLayout.LayoutParams(dp(44),dp(48)));
        tools.addView(historyIcon,new LinearLayout.LayoutParams(dp(44),dp(48)));
        tools.addView(switchView,new LinearLayout.LayoutParams(dp(44),dp(48)));
        tools.addView(managerIcon,new LinearLayout.LayoutParams(dp(44),dp(48)));
        tools.addView(gear,new LinearLayout.LayoutParams(dp(44),dp(48)));
        activeBoosts=new LinearLayout(activity);
        activeBoosts.setGravity(Gravity.CENTER);
        activeBoosts.setPadding(dp(8),0,dp(8),0);
        stack.addView(activeBoosts,new LinearLayout.LayoutParams(-1,dp(34)));
        for(int i=0;i<4;i++){
            LinearLayout badge=new LinearLayout(activity);
            badge.setGravity(Gravity.CENTER);
            activeBoosts.addView(badge,new LinearLayout.LayoutParams(0,-1,1));
            badge.addView(new AodBoostIcon(activity,i),new LinearLayout.LayoutParams(dp(22),dp(22)));
            TextView timer=boostTimer[i]=line(badge,13,WHITE,0);
            timer.setPadding(dp(5),0,0,0);
            timer.setSingleLine(true);
            timer.setAutoSizeTextTypeUniformWithConfiguration(dp(9),dp(13),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        }
        activeBoosts.setVisibility(View.INVISIBLE);
        if(split){
            map=new PowerMapView(activity);
            FrameLayout stage=new FrameLayout(activity);
            stage.addView(map,new FrameLayout.LayoutParams(-1,-1));
            battlePanel=new BattlePanel(activity,map);
            battlePanel.setVisibility(View.GONE);
            stage.addView(battlePanel,new FrameLayout.LayoutParams(-1,-1));
            stack.addView(stage,new LinearLayout.LayoutParams(-1,0,compact?.38f:.31f));
        }
        int gap=dp(3);
        LinearLayout statsBox=section(center,"Session gains",0,1);
        LinearLayout statsHeader=(LinearLayout)((LinearLayout)statsBox.getParent()).getChildAt(0);
        TextView snapshotBtn=new TextView(activity);
        snapshotBtn.setText("Snapshot");
        snapshotBtn.setTextColor(MINT);
        size(snapshotBtn,12);
        snapshotBtn.setGravity(Gravity.CENTER);
        snapshotBtn.setPadding(dp(10),dp(4),dp(10),dp(4));
        snapshotBtn.setBackground(Theme.shape(activity,0xff101514,0xff202927,10));
        snapshotBtn.setContentDescription("Open per-account session snapshot");
        snapshotBtn.setOnClickListener(v->showSessionSnapshots(root));
        LinearLayout.LayoutParams snapBtnLp=new LinearLayout.LayoutParams(-2,dp(28));
        snapBtnLp.rightMargin=dp(10);
        statsHeader.addView(snapshotBtn,statsHeader.getChildCount()-1,snapBtnLp);
        sessionAccountLabel=line(statsBox,12,WHITE,0);
        sessionAccountLabel.setTypeface(Theme.medium());
        sessionAccountLabel.setSingleLine(true);
        sessionAccountLabel.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sessionAccountLabel.setPadding(0,0,0,dp(2));
        LinearLayout first=metricRow(statsBox),second=metricRow(statsBox);
        TextView xVal=metric(first,"XP gained",MINT);
        TextView dVal=metric(first,"Stardust",MINT);
        TextView sVal=metric(first,"Elapsed",WHITE);
        TextView cVal=metric(second,"Caught  ›",MINT);
        View caughtTile=(View)cVal.getParent();
        caughtTile.setFocusable(true);
        caughtTile.setMinimumHeight(dp(48));
        caughtTile.setOnClickListener(v->showCatchHistory(root));
        dpadBackForHistory();
        TextView pVal=metric(second,"Stops spun",WHITE);
        TextView kVal=metric(second,"Walked",WHITE);
        android.widget.Switch ultraLow = new android.widget.Switch(activity);
        ultraLow.setText("Ultra-Low Resource");
        ultraLow.setTextColor(SOFT);
        size(ultraLow, 12);
        ultraLow.setMinHeight(dp(44));
        ultraLow.setChecked(Control.aodUltraLow());
        ultraLow.setOnCheckedChangeListener((button, checked) -> Control.setAodUltraLow(checked));
        layoutUpdates.add(() -> ultraLow.setChecked(Control.aodUltraLow()));
        statsBox.addView(ultraLow, new LinearLayout.LayoutParams(-1, -2));
        LinearLayout levelBox=card(center,-1,split?5:10);
        LinearLayout levelRow=new LinearLayout(activity);
        levelRow.setGravity(Gravity.CENTER_VERTICAL);
        levelBox.addView(levelRow,new LinearLayout.LayoutParams(-1,dp(22)));
        levelTitle=new TextView(activity);
        levelTitle.setTextColor(SOFT);
        size(levelTitle,14);
        levelTitle.setIncludeFontPadding(false);
        levelTitle.setFontFeatureSettings("tnum");
        levelTitle.setSingleLine(true);
        levelTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        levelRow.addView(levelTitle,new LinearLayout.LayoutParams(-2,-2));
        catchNotice.setPadding(dp(10),0,dp(8),0);
        catchNotice.setGravity(Gravity.END|Gravity.CENTER_VERTICAL);
        levelRow.addView(catchNotice,new LinearLayout.LayoutParams(0,-2,1f));
        xpGain=new TextView(activity);
        xpGain.setSingleLine(true);
        xpGain.setIncludeFontPadding(false);
        xpGain.setTextColor(MINT);
        size(xpGain,14);
        xpGain.setFontFeatureSettings("tnum");
        levelRow.addView(xpGain,new LinearLayout.LayoutParams(-2,-2));
        levelBox=foldable(levelBox,levelRow,"Trainer level",2);
        levelBar=new XpBar();
        LinearLayout.LayoutParams barParams=new LinearLayout.LayoutParams(-1,Math.max(1,dp(4)));
        barParams.topMargin=dp(6);
        levelBox.addView(levelBar,barParams);
        levelNumbers=line(levelBox,12,SOFT,4);
        levelNumbers.setSingleLine(true);
        levelNumbers.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout live=card(center,-1,10);
        sessionTitle=line(live,11,MINT,0);
        sessionTitle.setMaxLines(1);
        sessionTitle.setEllipsize(android.text.TextUtils.TruncateAt.END);
        sessionTitle.setLetterSpacing(.055f);
        sessionTitle.setTypeface(Typeface.DEFAULT_BOLD);
        live=foldable(live,sessionTitle,"Automation",4);
        modeValue=statRow(live,"Mode",WHITE,false,0);
        cycle=statRow(live,"Cycle",WHITE,false,gap);
        currentActivityCard = new LinearLayout(activity);
        currentActivityCard.setOrientation(LinearLayout.VERTICAL);
        currentActivityCard.setPadding(dp(12), dp(9), dp(12), dp(9));
        currentActivityCard.setBackground(Theme.shape(activity,0xff10241f,0xff29493f,10));
        LinearLayout.LayoutParams currentParams = new LinearLayout.LayoutParams(-1, -2);
        currentParams.topMargin = dp(8);
        live.addView(currentActivityCard, currentParams);
        currentActivityMeta = line(currentActivityCard, 11, MINT, 0);
        currentActivityTitle = line(currentActivityCard, 18, WHITE, 4);
        currentActivityTitle.setTypeface(Typeface.DEFAULT_BOLD);
        action = line(currentActivityCard, 12, SOFT, 4);
        planned=statRow(live,"Next",WHITE,false,gap);
        travel=statRow(live,"Movement",WHITE,false,gap);
        pilot=statRow(live,"Autopilot",SOFT,false,gap);
        for(TextView detail:new TextView[]{planned,travel}){
            detail.setSingleLine(false);
            detail.setLines(2);
            detail.setEllipsize(android.text.TextUtils.TruncateAt.END);
        }
        actionControls=new LinearLayout(activity);
        LinearLayout.LayoutParams controlsParams=new LinearLayout.LayoutParams(-1,-2);
        controlsParams.topMargin=dp(12);
        live.addView(actionControls,controlsParams);
        pauseAction=controlButton("Pause",MINT);
        skipAction=controlButton("Skip",WHITE);
        stopAction=controlButton("Stop",0xffffa49b);
        pauseAction.setOnClickListener(v->{AutomationManager.togglePause();updateDisplayAndSchedule();});
        skipAction.setOnClickListener(v->{AutomationManager.skipActivity();updateDisplayAndSchedule();});
        stopAction.setOnClickListener(v->{AutomationManager.setActive(false);updateDisplayAndSchedule();});

        LinearLayout collection=section(center,"Collection",10,8);
        spinCount=statRow(collection,"PokéStops · 24h",WHITE,false,gap);
        LinearLayout timing=new LinearLayout(activity);
        timing.setGravity(Gravity.CENTER_VERTICAL);
        collection.addView(timing,new LinearLayout.LayoutParams(-1,-2));
        slotLabel=line(timing,11,SOFT,4);
        countdown=line(timing,11,MINT,4);
        countdown.setGravity(Gravity.END);
        countdown.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1f));
        slotTime=line(collection,10,SOFT,0);
        slotTime.setGravity(Gravity.END);
        catchValue=statRow(collection,"Catching",WHITE,false,gap);
        spinValue=statRow(collection,"Spinning",WHITE,false,gap);
        LinearLayout history=section(center,"Activity",10,16);
        activityAccounts = line(history, 12, SOFT, 4);
        planActivity = new LinearLayout(activity);
        planActivity.setOrientation(LinearLayout.VERTICAL);
        history.addView(planActivity, new LinearLayout.LayoutParams(-1, -2));
        activityCycle = line(planActivity, 12, SOFT, 4);
        LinearLayout metricRow = activityMetricRow(planActivity);
        completed = activityMetric(metricRow, "Completed", MINT);
        pendingMetric = activityMetric(metricRow, "Pending", WHITE);
        metricRow = activityMetricRow(planActivity);
        skippedValue = activityMetric(metricRow, "Skipped", 0xffffca81);
        retryMetric = activityMetric(metricRow, "Retries", WHITE);
        estimateValue = statRow(planActivity, "Cycle estimate", WHITE, false, gap);
        breakValue = statRow(planActivity, "Next break", WHITE, false, gap);
        activityRows = new LinearLayout(activity);
        activityRows.setOrientation(LinearLayout.VERTICAL);
        planActivity.addView(activityRows, new LinearLayout.LayoutParams(-1, -2));
        recent = line(history, 12, SOFT, 10);
        recent.setLines(2);
        managerInfo=line(history,13,SOFT,10);
        managerInfo.setVisibility(View.GONE);
        managerInfo.setLineSpacing(dp(3),1);
        restart=line(history,13,SOFT,4);
        LinearLayout bag=section(center,"Item bag",10,32);
        bagValue=statRow(bag,"Items held",WHITE,false,0);
        freeSpace=statRow(bag,"Free space",SOFT,false,gap);
        String[] names={"Poké Balls","Great Balls","Ultra Balls"};
        for(int i=0;i<3;i++)ballValues[i]=statRow(bag,names[i],WHITE,false,gap);
        lastBagItemsKey="";
        bagItemsContainer=new LinearLayout(activity);
        bagItemsContainer.setOrientation(LinearLayout.VERTICAL);
        bag.addView(bagItemsContainer,new LinearLayout.LayoutParams(-1,-2));
        divide(bag);
        for(int i=0;i<4;i++)addBoost(bag,i);
        LinearLayout shiny=section(center,"Shiny hunting",10,128);
        shinyCard=(View)shiny.getParent();
        shinyCard.setVisibility(View.GONE);
        LinearLayout shinyHeader=(LinearLayout)((LinearLayout)shiny.getParent()).getChildAt(0);
        TextView shinyCatchesBtn=new TextView(activity);
        shinyCatchesBtn.setText("Catches ›");
        shinyCatchesBtn.setTextColor(MINT);
        size(shinyCatchesBtn,12);
        shinyCatchesBtn.setGravity(Gravity.CENTER);
        shinyCatchesBtn.setPadding(dp(10),dp(4),dp(10),dp(4));
        shinyCatchesBtn.setBackground(Theme.shape(activity,0xff101514,0xff202927,10));
        shinyCatchesBtn.setContentDescription("Open shiny catches");
        shinyCatchesBtn.setOnClickListener(v->showCatchHistory(root,true));
        LinearLayout.LayoutParams btnLp=new LinearLayout.LayoutParams(-2,dp(28));
        btnLp.rightMargin=dp(10);
        shinyHeader.addView(shinyCatchesBtn,shinyHeader.getChildCount()-1,btnLp);
        sniperBox=new LinearLayout(activity);
        ((LinearLayout)sniperBox).setOrientation(LinearLayout.VERTICAL);
        LinearLayout sniperTop=new LinearLayout(activity);
        sniperTop.setOrientation(LinearLayout.HORIZONTAL);
        sniperTop.setGravity(Gravity.CENTER_VERTICAL);
        sniperDot=new View(activity);
        LinearLayout.LayoutParams sDotLp=new LinearLayout.LayoutParams(dp(8),dp(8));
        sDotLp.rightMargin=dp(7);
        sniperTop.addView(sniperDot,sDotLp);
        TextView sniperTitle=new TextView(activity);
        sniperTitle.setText("Shiny Sniper");
        size(sniperTitle,compact?12:13);
        sniperTitle.setTypeface(Typeface.DEFAULT_BOLD);
        sniperTitle.setTextColor(WHITE);
        sniperTitle.setSingleLine(true);
        sniperTop.addView(sniperTitle,new LinearLayout.LayoutParams(0,-2,1f));
        sniperToggle=new TextView(activity);
        size(sniperToggle,11);
        sniperToggle.setTypeface(Typeface.DEFAULT_BOLD);
        sniperToggle.setGravity(Gravity.CENTER);
        sniperToggle.setPadding(dp(12),0,dp(12),0);
        sniperToggle.setOnClickListener(v->{ShundoSniper.toggle(activity);updateDisplayAndSchedule();});
        sniperTop.addView(sniperToggle,new LinearLayout.LayoutParams(-2,dp(26)));
        sniperScope=new TextView(activity);
        size(sniperScope,16);
        sniperScope.setGravity(Gravity.CENTER);
        sniperScope.setTypeface(Typeface.DEFAULT_BOLD);
        sniperScope.setOnClickListener(v->{
            sniperCumulative=!sniperCumulative;
            updateDisplayAndSchedule();
        });
        LinearLayout.LayoutParams scopeLp=new LinearLayout.LayoutParams(dp(32),dp(30));
        scopeLp.leftMargin=dp(6);
        sniperTop.addView(sniperScope,scopeLp);
        ((LinearLayout)sniperBox).addView(sniperTop,new LinearLayout.LayoutParams(-1,-2));
        sniperStep=line((LinearLayout)sniperBox,compact?11:12,SOFT,4);
        sniperStep.setLines(2);
        sniperStep.setEllipsize(android.text.TextUtils.TruncateAt.END);
        LinearLayout sniperCounts=new LinearLayout(activity);
        sniperCounts.setOrientation(LinearLayout.HORIZONTAL);
        LinearLayout.LayoutParams scLp=new LinearLayout.LayoutParams(-1,-2);
        scLp.topMargin=dp(6);
        String[] sLabels={"Visits","Checked","Shiny","Caught","Missed"};
        for(int i=0;i<5;i++){
            LinearLayout cell=new LinearLayout(activity);
            cell.setOrientation(LinearLayout.VERTICAL);
            cell.setGravity(Gravity.CENTER_HORIZONTAL);
            sniperNumbers[i]=new TextView(activity);
            size(sniperNumbers[i],compact?14:15);
            sniperNumbers[i].setTypeface(Typeface.DEFAULT_BOLD);
            sniperNumbers[i].setFontFeatureSettings("tnum");
            sniperNumbers[i].setSingleLine(true);
            sniperNumbers[i].setTextColor(WHITE);
            cell.addView(sniperNumbers[i]);
            TextView lbl=new TextView(activity);
            lbl.setText(sLabels[i]);
            size(lbl,10);
            lbl.setTextColor(SOFT);
            lbl.setSingleLine(true);
            cell.addView(lbl);
            sniperCounts.addView(cell,new LinearLayout.LayoutParams(0,-2,1f));
        }
        ((LinearLayout)sniperBox).addView(sniperCounts,scLp);
        sniperBox.setVisibility(View.GONE);
        shiny.addView(sniperBox,new LinearLayout.LayoutParams(-1,-2));
        sniperDivider=new View(activity);
        sniperDivider.setBackgroundColor(0xFF1F2826);
        LinearLayout.LayoutParams sdLp=new LinearLayout.LayoutParams(-1,1);
        sdLp.topMargin=dp(8);
        sdLp.bottomMargin=dp(8);
        sniperDivider.setVisibility(View.GONE);
        shiny.addView(sniperDivider,sdLp);
        String[] stats={"Scanner","Pokémon checked","Shinies found","Shinies caught","Shinies fled",
                        "Encounters · 24h","Last shiny","Last shiny IV"};
        for(int i=0;i<stats.length;i++)shinyStats[i]=statRow(shiny,stats[i],i==0||i==2?MINT:WHITE,false,i==0?0:gap);
        shinyStats[0].setLines(2);
        shinyStats[0].setEllipsize(android.text.TextUtils.TruncateAt.END);
        ((View)shinyStats[3].getParent()).setOnClickListener(v->showCatchHistory(root,true));
        ((View)shinyStats[4].getParent()).setOnClickListener(v->showCatchHistory(root,true,true));
        shinyNote=line(shiny,11,SOFT,6);
        shinyNote.setText("Area Catch is disabled while Shiny Scanner is on.");
        LinearLayout gyms=section(center,"Gym defence",10,64);
        defenderCount=statRow(gyms,"Defending",MINT,false,gap);
        defenderCoins=statRow(gyms,"Coins earned today",WHITE,false,gap);
        defenderRows=new LinearLayout(activity);
        defenderRows.setOrientation(LinearLayout.VERTICAL);
        gyms.addView(defenderRows,new LinearLayout.LayoutParams(-1,-2));
        Button returnBtn = new Button(activity);
        returnBtn.setText("Return to game");
        returnBtn.setAllCaps(false);
        size(returnBtn,14);
        returnBtn.setTypeface(Typeface.DEFAULT_BOLD);
        returnBtn.setTextColor(0xFFE6E6E6);
        returnBtn.setMinHeight(dp(46));
        returnBtn.setPadding(dp(30), dp(10), dp(30), dp(10));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0x0EFFFFFF);
        btnBg.setStroke(Math.max(1, dp(1)), 0x2EFFFFFF);
        btnBg.setCornerRadius(dp(23));
        returnBtn.setBackground(btnBg);
        returnBtn.setOnClickListener(v -> returnToGame());
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(-2, -2);
        size(returnBtn,14);
        btnParams.topMargin=dp(4);btnParams.bottomMargin=dp(6);
        android.widget.ScrollView scroll=new android.widget.ScrollView(activity);
        scroll.setFillViewport(false);scroll.setClipToPadding(false);
        scroll.addView(center,new FrameLayout.LayoutParams(-1,-2));
        if(split){
            LinearLayout lower=new LinearLayout(activity);
            lower.setGravity(Gravity.CENTER_HORIZONTAL);
            lower.setOrientation(LinearLayout.VERTICAL);
            stack.addView(lower,new LinearLayout.LayoutParams(-1,0,compact?.62f:.69f));
            lower.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            resumeWalk=new Button(activity);resumeWalk.setAllCaps(false);resumeWalk.setText("Resume AutoWalk");
            resumeWalk.setVisibility(PowerMapView.canWalkHere()&&MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
            resumeWalk.setOnClickListener(v->{try{if(PowerMapView.canWalkHere())MapWalkDetour.resume();}
                catch(IllegalArgumentException e){android.widget.Toast.makeText(activity,e.getMessage(),0).show();}
                resumeWalk.setVisibility(PowerMapView.canWalkHere()&&MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
            });
            lower.addView(resumeWalk,new LinearLayout.LayoutParams(-2,-2));
            lower.addView(returnBtn,btnParams);
        }else{
            center.setGravity(Gravity.TOP|Gravity.CENTER_HORIZONTAL);
            stack.setGravity(Gravity.CENTER_HORIZONTAL);
            stack.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            stack.addView(returnBtn,btnParams);
        }
        this.content = center;
        this.sessionVal = sVal;
        this.xpVal = xVal;
        this.dustVal = dVal;
        this.caughtVal = cVal;
        this.stopsVal = pVal;
        this.kmVal = kVal;

        dashboardView=root;
        host.removeAllViews();
        host.addView(root, new FrameLayout.LayoutParams(-1, -1));
        if(Control.pureBlackAod())showPureBlack();
        updateDisplayAndSchedule();
    }

    private LinearLayout archivePage;
    private LinearLayout snapshotPage;
    private TextView snapshotVisitTiming;
    private AodCatches archivedRows;
    private String archivedSummary;

    private void closeHistoryPages(){
        closeCatchHistory();
        if(snapshotPage!=null&&snapshotPage.getParent() instanceof ViewGroup)
            ((ViewGroup)snapshotPage.getParent()).removeView(snapshotPage);
        snapshotPage=null;
        snapshotVisitTiming=null;
        if(archivePage!=null&&archivePage.getParent() instanceof ViewGroup)
            ((ViewGroup)archivePage.getParent()).removeView(archivePage);
        archivePage=null;
    }

    private void showSessionSnapshots(FrameLayout root){
        closeHistoryPages();
        final LinearLayout page=snapshotPage=new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        page.setClickable(true);
        page.setPadding(dp(16),dp(8),dp(16),dp(12));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);
        lp.topMargin=dp(60);
        root.addView(page,lp);
        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(header,new LinearLayout.LayoutParams(-1,-2));
        Button back=historyButton("‹ Back");
        back.setOnClickListener(v->closeHistoryPages());
        header.addView(back,new LinearLayout.LayoutParams(dp(80),dp(44)));
        TextView title=line(header,16,MINT,0);
        title.setText("Session snapshot");
        title.setPadding(dp(12),0,0,0);
        title.setTypeface(Theme.medium());
        title.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        Button refresh=historyButton("Refresh");
        refresh.setOnClickListener(v->showSessionSnapshots(root));
        header.addView(refresh,new LinearLayout.LayoutParams(-2,dp(40)));
        divide(page);
        android.widget.ScrollView scroller=new android.widget.ScrollView(activity);
        LinearLayout listBox=new LinearLayout(activity);
        listBox.setOrientation(LinearLayout.VERTICAL);
        scroller.addView(listBox,new FrameLayout.LayoutParams(-1,-2));
        page.addView(scroller,new LinearLayout.LayoutParams(-1,0,1));

        List<AodSessionSnapshots.RotationRow> rotation=AutomationManagerMultiAccount.snapshotRows(sessionAccount);
        if(!rotation.isEmpty()){
            for(int i=0;i<rotation.size();i++){
                AodSessionSnapshots.RotationRow row=rotation.get(i);
                addSessionSnapshotCard(listBox,row.entry,row,i+1);
            }
            return;
        }

        List<AodSessionSnapshots.Entry> entries=AodSessionSnapshots.list();
        if(entries.isEmpty()&&!AutomationManagerMultiAccount.running()){
            entries=java.util.Collections.singletonList(AodSessionSnapshots.captureCurrent(sessionAccount,
                System.currentTimeMillis()-sessionActivatedAtMs,baselineValues,
                AutomationManager.active()?"Running":"AMOLED active"));
        }
        if(entries.isEmpty()){
            line(listBox,13,SOFT,12).setText("No account snapshots recorded yet.");
            return;
        }
        for(AodSessionSnapshots.Entry entry:entries) addSessionSnapshotCard(listBox,entry,null,0);
    }

    private void addSessionSnapshotCard(LinearLayout listBox,AodSessionSnapshots.Entry entry,
                                        AodSessionSnapshots.RotationRow rotation,int position){
        LinearLayout itemCard=new LinearLayout(activity);
        itemCard.setOrientation(LinearLayout.VERTICAL);
        itemCard.setPadding(dp(12),dp(10),dp(12),dp(10));
        boolean isCurrent=rotation==null?entry.accountId.equals(sessionAccount):rotation.current;
        itemCard.setBackground(Theme.shape(activity,isCurrent?0xff10241f:0xff101514,isCurrent?MINT:0xff202927,10));
        LinearLayout.LayoutParams cardLp=new LinearLayout.LayoutParams(-1,-2);
        cardLp.topMargin=dp(8);
        listBox.addView(itemCard,cardLp);
        LinearLayout top=new LinearLayout(activity);
        top.setGravity(Gravity.CENTER_VERTICAL);
        itemCard.addView(top,new LinearLayout.LayoutParams(-1,-2));
        TextView acct=line(top,14,WHITE,0);
        acct.setTypeface(Theme.medium());
        acct.setText(rotation==null?entry.accountName+(isCurrent?" (current)":""):position+". "+entry.accountName);
        acct.setSingleLine(true);
        acct.setEllipsize(android.text.TextUtils.TruncateAt.END);
        acct.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        int trainerLevel=entry.levelForDisplay();
        TextView level=line(top,11,SOFT,0);
        level.setText(trainerLevel>0?"Lv. "+trainerLevel:"Lv. —");
        level.setContentDescription(trainerLevel>0?"Trainer level "+trainerLevel:"Trainer level unknown");
        level.setPadding(dp(6),0,0,0);
        level.setSingleLine(true);
        TextView status=line(top,11,MINT,0);
        String outcome=rotation==null?entry.status:rotation.status;
        status.setText(outcome);
        status.setPadding(dp(8),0,0,0);
        String stLower=outcome.toLowerCase(Locale.US);
        if(stLower.contains("skip")||stLower.contains("fail")||stLower.contains("watchdog")||stLower.contains("interrupt"))
            status.setTextColor(0xffffca81);
        status.setMaxWidth(dp(164));
        status.setMaxLines(2);
        status.setEllipsize(android.text.TextUtils.TruncateAt.END);
        if(rotation!=null){
            String turns=String.format(Locale.getDefault(),"Completed turns: %,d",rotation.completedTurns);
            line(itemCard,11,SOFT,4).setText(isCurrent?"Current account · "+turns:turns);
            if(isCurrent){
                snapshotVisitTiming=line(itemCard,12,MINT,4);
                updateSnapshotVisitTiming();
            }
            if(!rotation.hasSnapshot)return;
        }
        LinearLayout first=metricRow(itemCard),second=metricRow(itemCard);
        metric(first,"XP gained",MINT).setText(entry.hasStats?String.format(Locale.US,"+%,d",entry.xp):"—");
        metric(first,"Stardust",MINT).setText(entry.hasStats?String.format(Locale.US,"+%,d",entry.dust):"—");
        metric(first,rotation==null?"Elapsed":"Session elapsed",WHITE)
            .setText(AodSessionSnapshots.formatElapsed(entry.elapsedMs));
        metric(second,"Caught",MINT).setText(String.format(Locale.US,"%,d",entry.caught));
        metric(second,"Stops spun",WHITE).setText(entry.hasStats?String.format(Locale.US,"%,d",entry.stops):"—");
        metric(second,"Walked",WHITE).setText(entry.hasStats?String.format(Locale.US,"%.1f km",entry.km):"—");
    }

    private void updateSnapshotVisitTiming(){
        if(snapshotVisitTiming==null)return;
        AutomationManagerMultiAccount.VisitTiming timing=AutomationManagerMultiAccount.visitTiming(sessionAccount);
        int visibility=timing==null?View.GONE:View.VISIBLE;
        if(snapshotVisitTiming.getVisibility()!=visibility)snapshotVisitTiming.setVisibility(visibility);
        if(timing==null)return;
        String elapsed=AodSessionSnapshots.formatElapsed(timing.elapsedMs);
        String remaining=AodSessionSnapshots.formatElapsed(timing.remainingMs);
        textIfChanged(snapshotVisitTiming,"Visit played "+elapsed+" · "
            +(timing.waitingForActivity?"Switching after this activity":remaining+" left"));
    }

    private Button historyButton(String text){
        Button button=new Button(activity);
        button.setText(text);
        button.setAllCaps(false);
        button.setTextColor(MINT);
        button.setBackground(Theme.shape(activity,0xff101514,0xff202927,12));
        return button;
    }

    private String sessionDate(long time){
        return new SimpleDateFormat(DateFormat.is24HourFormat(activity)
            ?"MMM d, yyyy  ·  HH:mm:ss":"MMM d, yyyy  ·  h:mm:ss a",Locale.getDefault()).format(new Date(time));
    }

    private String sessionDay(long time){
        return new SimpleDateFormat("MMM d, yyyy",Locale.getDefault()).format(new Date(time));
    }

    private String savedSummary(org.json.JSONObject entry)throws org.json.JSONException{
        long start=entry.getLong("start"),end=entry.getLong("end");
        String summary=sessionDate(start)+"\n"+(entry.optBoolean("managed")?"Automation Manager":"AMOLED")
            +"  ·  "+formatElapsed(Math.max(0,end-start))+(entry.optBoolean("finished")?"":"  ·  Last saved")
            +"\nCaught "+entry.getLong("caught")+"  ·  Fled "+entry.getJSONArray("fled").length();
        if(entry.has("xp"))summary+=String.format(Locale.getDefault(),
            "\n+%,d XP  ·  +%,d Stardust\n%,d stops  ·  %.1f km",entry.getLong("xp"),entry.getLong("dust"),
            entry.getLong("stops"),entry.getDouble("km"));
        return summary;
    }

    private void openArchive(FrameLayout root){
        closeHistoryPages();
        final String account=AccountProfiles.currentId();
        final LinearLayout page=archivePage=new LinearLayout(activity);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setBackgroundColor(Color.BLACK);
        page.setClickable(true);
        page.setPadding(dp(16),dp(8),dp(16),dp(12));
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);
        lp.topMargin=dp(60);
        root.addView(page,lp);
        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        page.addView(header,new LinearLayout.LayoutParams(-1,-2));
        Button back=historyButton("‹ Back");
        back.setOnClickListener(v->closeHistoryPages());
        header.addView(back,new LinearLayout.LayoutParams(dp(80),dp(44)));
        TextView title=line(header,16,MINT,0);
        title.setText("Session history");
        title.setPadding(dp(12),0,0,0);
        title.setTypeface(Theme.medium());
        TextView note=line(page,12,SOFT,12);
        note.setText("Loading saved sessions…");
        android.widget.ListView list=new android.widget.ListView(activity);
        list.setDivider(new android.graphics.drawable.ColorDrawable(0xff1a2624));
        list.setDividerHeight(Math.max(1,dp(1)));
        page.addView(list,new LinearLayout.LayoutParams(-1,0,1));
        Button clear=historyButton("Clear saved history");
        clear.setTextColor(0xffffa49b);
        clear.setVisibility(View.GONE);
        page.addView(clear,new LinearLayout.LayoutParams(-1,dp(44)));
        final java.io.File directory;
        if(!AodArchive.verified(account)){note.setText("Waiting for account verification.");return;}
        try{directory=AodArchive.directory();}
        catch(RuntimeException e){note.setText("Session storage unavailable.");return;}
        AodArchive.IO.execute(()->{
            try{
                java.io.File[] files=AodArchive.list(directory);
                handler.post(()->{
                    if(page!=archivePage||!AodArchive.verified(account))return;
                    String message=files.length==0?"No previous sessions saved.":"Grouped by day  ·  Tap a session for details";
                    note.setText(AodArchive.writeFailed()?"Could not save the last update. Check storage.":message);
                    final List<java.io.File> sessions=new ArrayList<>();
                    final List<String> rows=new ArrayList<>();
                    String previousDay=null;
                    for(java.io.File file:files){
                        long start=AodArchive.start(file);
                        String day=sessionDay(start);
                        if(!day.equals(previousDay)){
                            rows.add(day);
                            sessions.add(null);
                            previousDay=day;
                        }
                        rows.add("    "+sessionDate(start).substring(day.length()).trim()+"    ›");
                        sessions.add(file);
                    }
                    list.setAdapter(new android.widget.BaseAdapter(){
                        public int getCount(){return rows.size();}
                        public java.io.File getItem(int i){return sessions.get(i);}
                        public long getItemId(int i){return i;}
                        public View getView(int i,View recycled,ViewGroup parent){
                            TextView label=recycled==null?new TextView(activity):(TextView)recycled;
                            boolean heading=sessions.get(i)==null;
                            label.setTextColor(heading?MINT:WHITE);
                            size(label,heading?13:14);
                            label.setTypeface(heading?Theme.medium():Typeface.DEFAULT);
                            label.setPadding(0,dp(heading?12:18),0,dp(heading?6:18));
                            label.setText(rows.get(i));
                            return label;
                        }
                    });
                    list.setOnItemClickListener((parent,view,index,id)->{
                        if(sessions.get(index)==null)return;
                        if(!AodArchive.verified(account))return;
                        list.setEnabled(false);
                        AodArchive.IO.execute(()->{
                            try{
                                org.json.JSONObject record=AodArchive.read(sessions.get(index));
                                AodCatches restoredRows=AodCatches.restore(record);
                                handler.post(()->{
                                    if(page!=archivePage||!AodArchive.verified(account))return;
                                    list.setEnabled(true);
                                    try{
                                        archivedSummary=savedSummary(record);
                                        archivedRows=restoredRows;
                                        showCatchHistory(root,false);
                                    }catch(org.json.JSONException e){note.setText("Session details unavailable.");}
                                });
                            }catch(Exception e){
                                handler.post(()->{if(page==archivePage){list.setEnabled(true);note.setText("Could not read that session.");}});
                            }
                        });
                    });
                    if(files.length>0)clear.setVisibility(View.VISIBLE);
                    clear.setOnClickListener(v->new android.app.AlertDialog.Builder(activity)
                        .setTitle("Clear saved history?")
                        .setMessage("Delete all "+files.length+" saved sessions for this account? The current session will continue.")
                        .setNegativeButton("Cancel",null)
                        .setPositiveButton("Clear",(d,which)->{
                            if(page!=archivePage||!AodArchive.verified(account))return;
                            clear.setEnabled(false);
                            list.setEnabled(false);
                            AodArchive.IO.execute(()->{
                                boolean ok=true;
                                for(java.io.File file:files)if(!file.delete()&&file.exists())ok=false;
                                boolean cleared=ok;
                                handler.post(()->{
                                    if(page!=archivePage)return;
                                    if(cleared)openArchive(root);
                                    else{note.setText("Some sessions could not be deleted.");clear.setEnabled(true);list.setEnabled(true);}
                                });
                            });
                        }).show());
                });
            }catch(Exception e){handler.post(()->{if(page==archivePage)note.setText("Could not read saved sessions.");});}
        });
    }

    private LinearLayout catchPage;
    private android.widget.ListView catchList;
    private TextView catchHeading;
    private CatchAdapter catchAdapter;
    private int catchRevision;
    private boolean shinyHistoryOnly,showFled;
    private Button catchesTab,fledTab;
    private TextView historyEmpty;
    private long sessionCatchTotal;

    private void dpadBackForHistory(){
        dialog.setOnKeyListener((d,key,event)->{
            if(key!=android.view.KeyEvent.KEYCODE_BACK||(catchPage==null&&archivePage==null&&snapshotPage==null))return false;
            if(event.getAction()==android.view.KeyEvent.ACTION_UP){
                if(catchPage!=null)closeCatchHistory();else closeHistoryPages();
            }
            return true;
        });
    }

    private void closeCatchHistory(){
        if(catchPage==null)return;
        ViewGroup parent=(ViewGroup)catchPage.getParent();
        if(parent!=null)parent.removeView(catchPage);
        catchPage=null;catchAdapter=null;catchList=null;catchHeading=null;
        catchesTab=fledTab=null;historyEmpty=null;
        archivedRows=null;archivedSummary=null;
    }

    private void showCatchHistory(FrameLayout root){showCatchHistory(root,false);}
    private void showCatchHistory(FrameLayout root,boolean shinyOnly){
        showCatchHistory(root,shinyOnly,false);
    }
    private void showCatchHistory(FrameLayout root,boolean shinyOnly,boolean fled){
        if(catchPage!=null)return;
        shinyHistoryOnly=shinyOnly;
        catchPage=new LinearLayout(activity);
        catchPage.setOrientation(LinearLayout.VERTICAL);
        catchPage.setBackgroundColor(Color.BLACK);
        catchPage.setClickable(true);
        catchPage.setPadding(dp(16),dp(8),dp(16),dp(12));
        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        catchPage.addView(header,new LinearLayout.LayoutParams(-1,-2));
        Button back=new Button(activity);
        back.setText("‹ Back");back.setAllCaps(false);back.setTextColor(MINT);
        back.setBackground(Theme.shape(activity,0xff101514,0xff202927,12));
        back.setOnClickListener(v->closeCatchHistory());
        header.addView(back,new LinearLayout.LayoutParams(dp(84),dp(44)));
        catchHeading=line(header,16,MINT,0);
        catchHeading.setPadding(dp(14),0,0,0);
        catchHeading.setTypeface(Theme.medium());
        catchHeading.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        if(archivedSummary!=null)line(catchPage,12,SOFT,10).setText(archivedSummary);
        LinearLayout tabs=new LinearLayout(activity);
        catchPage.addView(tabs,new LinearLayout.LayoutParams(-1,dp(44)));
        catchesTab=new Button(activity);
        fledTab=new Button(activity);
        for(Button tab:new Button[]{catchesTab,fledTab}){
            tab.setAllCaps(false);
            tab.setTextSize(14);
            tab.setStateListAnimator(null);
            tabs.addView(tab,new LinearLayout.LayoutParams(0,-1,1));
        }
        catchesTab.setText("Catches");
        fledTab.setText("Fled");
        catchesTab.setOnClickListener(v->selectHistory(false));
        fledTab.setOnClickListener(v->selectHistory(true));
        line(catchPage,12,SOFT,12).setText("Newest first  ·  IVs in Attack / Defense / HP order");
        divide(catchPage);
        catchList=new android.widget.ListView(activity);
        catchList.setBackgroundColor(Color.BLACK);
        catchList.setCacheColorHint(Color.BLACK);
        catchList.setDivider(new android.graphics.drawable.ColorDrawable(0xff1a2624));
        catchList.setDividerHeight(Math.max(1,dp(1)));
        catchPage.addView(catchList,new LinearLayout.LayoutParams(-1,0,1));
        historyEmpty=line(catchPage,14,SOFT,18);
        catchList.setEmptyView(historyEmpty);
        catchAdapter=new CatchAdapter();
        catchList.setAdapter(catchAdapter);
        catchRevision=-1;
        FrameLayout.LayoutParams lp=new FrameLayout.LayoutParams(-1,-1);
        lp.topMargin=dp(60);
        root.addView(catchPage,lp);
        selectHistory(fled);
    }

    private void selectHistory(boolean fled){
        showFled=fled;
        for(Button tab:new Button[]{catchesTab,fledTab}){
            boolean selected=(tab==fledTab)==fled;
            tab.setSelected(selected);
            tab.setTextColor(selected?MINT:SOFT);
            tab.setBackground(Theme.shape(activity,selected?0xff10241f:Color.BLACK,selected?MINT:0xff202927,10));
        }
        historyEmpty.setText(fled?(shinyHistoryOnly?"No shiny Pokémon have fled.":"No Pokémon have fled.")
            :(shinyHistoryOnly?"No shiny catches yet.":"No catches yet."));
        catchRevision=-1;
        refreshCatchHistory();
        catchList.setSelection(0);
    }

    private void refreshCatchHistory(){
        if(catchPage==null)return;
        AodCatches data=archivedRows!=null?archivedRows:Control.aodCatches;
        int revision=data.revision();
        if(revision==catchRevision)return;
        catchRevision=revision;
        int first=catchList.getFirstVisiblePosition();
        View top=catchList.getChildAt(0);
        int offset=top==null?0:top.getTop();
        int previous=catchAdapter.count;
        catchAdapter.rebuild(data);
        int added=catchAdapter.count-previous;
        String title=showFled?(shinyHistoryOnly?"Shiny fled":"Fled"):(shinyHistoryOnly?"Shiny catches":"Session catches");
        textIfChanged(catchHeading,title+" · "+catchAdapter.count);
        catchAdapter.notifyDataSetChanged();
        if(first>0&&added>0)catchList.setSelectionFromTop(first+added,offset);
    }

    private final class CatchAdapter extends android.widget.BaseAdapter {
        final org.json.JSONObject names=PokemonSpeciesDialog.readNames(activity);
        AodCatches.Notice[] rows=new AodCatches.Notice[0];
        int count;
        void rebuild(AodCatches data){
            rows=data.recent(shinyHistoryOnly,showFled,400);
            count=rows.length;
        }
        public int getCount(){return count;}
        public long getItemId(int position){return count-1-position;}
        public AodCatches.Notice getItem(int position){return rows[position];}
        public boolean areAllItemsEnabled(){return false;}
        public boolean isEnabled(int position){return false;}
        public View getView(int position,View recycled,ViewGroup parent){
            LinearLayout row=(LinearLayout)recycled;
            if(row==null){
                row=new LinearLayout(activity);row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(0,dp(12),0,dp(12));
                LinearLayout title=new LinearLayout(activity);
                title.setGravity(Gravity.CENTER_VERTICAL);
                row.addView(title,new LinearLayout.LayoutParams(-1,-2));
                TextView name=line(title,15,WHITE,0);name.setTypeface(Theme.medium());
                name.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                line(title,12,MINT,0);
                line(row,13,SOFT,5);
            }
            AodCatches.Notice item=getItem(position);
            LinearLayout title=(LinearLayout)row.getChildAt(0);
            ((TextView)title.getChildAt(0)).setText(item.name(names));
            TextView status=(TextView)title.getChildAt(1);
            status.setText(item.status());
            status.setTextColor(showFled?0xffffca81:MINT);
            ((TextView)row.getChildAt(1)).setText(item.sum<0?"CP and IVs unavailable":(item.cp>0?"CP "+item.cp+"   ·   ":"")
                +item.percent()+" IV   ·   "+item.atk+" / "+item.def+" / "+item.hp);
            return row;
        }
    }

    private void switchMode(FrameLayout host, int mode) {
        if (closed || !showing || dialog == null || !dialog.isShowing()
                || activity.isFinishing() || activity.isDestroyed()) return;
        closeHistoryPages();
        Control.setPowerMode(mode);
        renderMode(host);
    }

    private TextView clockCell(LinearLayout row,int color){
        TextView cell=new TextView(activity);
        cell.setTextColor(color);
        cell.setTypeface(Theme.medium());
        cell.setFontFeatureSettings("tnum");
        size(cell,16);
        cell.setMaxLines(2);
        cell.setAutoSizeTextTypeUniformWithConfiguration(dp(10),dp(18),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        row.addView(cell,new LinearLayout.LayoutParams(0,dp(54),1));
        cell.setGravity(Gravity.CENTER_VERTICAL);
        return cell;
    }
    private Button controlButton(String name,int tint){
        Button button=new Button(activity);
        button.setAllCaps(false);button.setText(name);size(button,13);
        button.setTextColor(tint);button.setMinWidth(0);button.setPadding(0,0,0,0);
        button.setBackground(Theme.shape(activity,0xff101514,0xff202927,12));
        LinearLayout.LayoutParams lp=new LinearLayout.LayoutParams(0,dp(44),1);
        lp.setMarginEnd(dp(4));actionControls.addView(button,lp);
        return button;
    }
    private LinearLayout section(LinearLayout parent,String title,int gap,int bit){
        LinearLayout box=card(parent,-1,gap);
        TextView header=line(box,13,MINT,0);
        header.setTypeface(Theme.medium());
        header.setText(title);
        header.setLayoutParams(new LinearLayout.LayoutParams(-1,-2));
        return foldable(box,header,title,bit);
    }

    private LinearLayout foldable(LinearLayout box,View title,String name,int bit){
        box.removeView(title);
        LinearLayout header=new LinearLayout(activity);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setMinimumHeight(dp(44));
        header.addView(title,new LinearLayout.LayoutParams(0,-2,1));
        TextView arrow=line(header,16,MINT,0);
        arrow.setText("▾");
        box.addView(header,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout body=card(box,-1,0);
        header.setFocusable(true);
        android.content.SharedPreferences layout=activity.getSharedPreferences("aod-layout",0);
        Runnable sync=()->{
            boolean expand=(layout.getInt("collapsed",0)&bit)==0;
            body.setVisibility(expand?View.VISIBLE:View.GONE);
            arrow.setText(expand?"▾":"▸");
            arrow.setContentDescription((expand?"Collapse ":"Expand ")+name);
        };
        sync.run();
        layoutUpdates.add(sync);
        header.setOnClickListener(v->{
            int mask=layout.getInt("collapsed",0);
            layout.edit().putInt("collapsed",mask^bit).apply();
            sync.run();
            if(Control.aodUltraLow()&&body.getVisibility()==View.VISIBLE)updateDisplayAndSchedule();
        });
        return body;
    }

    private void addBoost(LinearLayout bag,int i){
        LinearLayout row=new LinearLayout(activity);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(0,dp(5),0,dp(5));
        bag.addView(row,new LinearLayout.LayoutParams(-1,-2));
        LinearLayout.LayoutParams icon=new LinearLayout.LayoutParams(dp(24),dp(24));
        icon.setMarginEnd(dp(10));
        row.addView(new AodBoostIcon(activity,i),icon);
        LinearLayout info=card(row,-1,0);
        info.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
        boostName[i]=line(info,13,WHITE,0);
        boostState[i]=line(info,12,SOFT,3);
        Button use=useBoost[i]=new Button(activity);
        use.setAllCaps(false);use.setText("Use now");size(use,12);
        use.setContentDescription("Use "+AodBoosts.NAMES[i]+" now");
        use.setTextColor(MINT);use.setBackground(Theme.shape(activity,0xff101514,0xff202927,12));
        row.addView(use,new LinearLayout.LayoutParams(dp(96),dp(44)));
        use.setOnClickListener(v->{
            Control.aodBoosts.request(i,android.os.SystemClock.elapsedRealtime());
            updateBoosts();
        });
    }

    private static String boostOffMapReason(){
        if(AutoGym.running())return "Auto Gym in progress";
        if(AutoRaid.running())return "Auto Raid in progress";
        if(AutoRocket.running())return "Auto Rocket in progress";
        if(AutoMax.running())return "Auto Max in progress";
        return "Only usable from the map";
    }

    private void updateBoosts(){
        long now=android.os.SystemClock.elapsedRealtime();
        AodBoosts boosts=Control.aodBoosts;
        String offMapReason=boostOffMapReason();
        boolean any=false;
        for(int i=0;i<4;i++){
            String timer=boosts.timer(i,now);
            boolean active=!timer.isEmpty();
            any|=active;
            View badge=activeBoosts.getChildAt(i);
            badge.setVisibility(active?View.VISIBLE:View.GONE);
            if(active){
                textIfChanged(boostTimer[i],timer);
                badge.setContentDescription(AodBoosts.NAMES[i]+("—".equals(timer)?", time unknown":", "+timer+" remaining"));
            }
            boostState[i].setTextColor(active?MINT:SOFT);
            textIfChanged(boostName[i],boosts.name(i,now));
            textIfChanged(boostState[i],boosts.status(i,now,offMapReason));
            boolean enabled=boosts.available(i,now);
            useBoost[i].setEnabled(enabled);
            useBoost[i].setAlpha(enabled?1f:.4f);
        }
        activeBoosts.setVisibility(any?View.VISIBLE:View.INVISIBLE);
    }
    private LinearLayout metricRow(LinearLayout parent){
        LinearLayout row=new LinearLayout(activity);
        row.setBaselineAligned(false);
        parent.addView(row,new LinearLayout.LayoutParams(-1,-2));
        return row;
    }
    private TextView metric(LinearLayout row,String label,int tint){
        LinearLayout cell=new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        row.addView(cell,new LinearLayout.LayoutParams(0,-2,1));
        cell.setPadding(0,dp(5),0,0);
        TextView value=line(cell,16,tint,2);
        line(cell,10,SOFT,0).setText(label);
        value.setTypeface(Typeface.create("sans-serif-light",0));value.setMaxLines(1);
        value.setLayoutParams(new LinearLayout.LayoutParams(-1,dp(21)));
        value.setAutoSizeTextTypeUniformWithConfiguration(dp(10),dp(17),1,android.util.TypedValue.COMPLEX_UNIT_PX);
        return value;
    }
    private LinearLayout activityMetricRow(LinearLayout parent) {
        LinearLayout row = new LinearLayout(activity);
        row.setPadding(0, dp(4), 0, dp(2));
        parent.addView(row, new LinearLayout.LayoutParams(-1, -2));
        return row;
    }

    private TextView activityMetric(LinearLayout parent, String label, int color) {
        LinearLayout cell = new LinearLayout(activity);
        cell.setOrientation(LinearLayout.VERTICAL);
        cell.setPadding(dp(10), dp(6), dp(10), dp(6));
        cell.setBackground(Theme.shape(activity, 0xff101514, 0xff202927, 8));
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, -2, 1f);
        if (parent.getChildCount() > 0) params.leftMargin = dp(6);
        parent.addView(cell, params);
        TextView value = line(cell, 18, color, 0);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        line(cell, 11, SOFT, 2).setText(label);
        return value;
    }

    private void updateActivityRows(AutomationManager.ActivityDashboard dashboard) {
        planActivity.setVisibility(dashboard == null ? View.GONE : View.VISIBLE);
        if (dashboard == null) {
            activityRows.removeAllViews();
            return;
        }
        String heading = "Cycle " + dashboard.cycle;
        textIfChanged(activityCycle, dashboard.result.isEmpty() ? heading : heading + " · " + dashboard.result);
        textIfChanged(completed, String.valueOf(dashboard.completed));
        textIfChanged(pendingMetric, String.valueOf(dashboard.pending));
        textIfChanged(skippedValue, String.valueOf(dashboard.skipped));
        textIfChanged(retryMetric, String.valueOf(dashboard.retries));
        textIfChanged(estimateValue, dashboard.estimate);
        textIfChanged(breakValue, dashboard.nextBreak);
        java.util.List<AutomationManager.DashboardStep> steps = dashboard.steps;
        if (activityRows.getChildCount() != steps.size()) {
            activityRows.removeAllViews();
            for (int i = 0; i < steps.size(); i++) {
                LinearLayout row = new LinearLayout(activity);
                row.setOrientation(LinearLayout.VERTICAL);
                row.setPadding(dp(10), dp(8), dp(10), dp(8));
                LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
                params.topMargin = dp(6);
                activityRows.addView(row, params);
                line(row, 14, WHITE, 0).setTypeface(Typeface.DEFAULT_BOLD);
                line(row, 12, SOFT, 4);
                line(row, 12, 0xffffca81, 4);
            }
        }
        for (int i = 0; i < steps.size(); i++) {
            AutomationManager.DashboardStep step = steps.get(i);
            LinearLayout row = (LinearLayout) activityRows.getChildAt(i);
            int color;
            String label;
            switch (step.state) {
                case RUNNING: label = "Running"; color = MINT; break;
                case PAUSED: label = "Paused"; color = 0xffffca81; break;
                case COMPLETED: label = "Completed"; color = MINT; break;
                case DEFERRED: label = "Deferred"; color = 0xffffca81; break;
                case SKIPPED: label = "Skipped"; color = 0xffffca81; break;
                case GAVE_UP: label = "Gave up"; color = 0xffffca81; break;
                case STOPPED: label = "Stopped"; color = SOFT; break;
                default: label = "Pending"; color = SOFT; break;
            }
            boolean current = step.state == AutomationManager.ActivityState.RUNNING
                || step.state == AutomationManager.ActivityState.PAUSED;
            if (row.getTag() != step.state) {
                row.setTag(step.state);
                row.setBackground(Theme.shape(activity, current ? 0xff10241f : 0xff101514,
                    current ? color : 0xff202927, 10));
            }
            textIfChanged((TextView) row.getChildAt(0), step.title);
            TextView detail = (TextView) row.getChildAt(1);
            detail.setTextColor(color);
            String info = step.attempts == 0 ? label : label + " · " + activityTimeAndTries(step);
            if (step.target > 0) info += " · " + step.current + "/" + step.target;
            if (step.total > 0) info += " · " + step.total + " total";
            textIfChanged(detail, info);
            TextView reason = (TextView) row.getChildAt(2);
            textIfChanged(reason, step.reason);
            reason.setVisibility(step.reason.isEmpty() ? View.GONE : View.VISIBLE);
        }
    }

    private static String activityTimeAndTries(AutomationManager.DashboardStep step) {
        long seconds = step.elapsedMs / 1000;
        String duration = seconds == 0 ? "<1s" :
            seconds >= 3600 ? String.format(Locale.US, "%dh %02dm", seconds / 3600, (seconds / 60) % 60) :
            seconds >= 60 ? String.format(Locale.US, "%dm %02ds", seconds / 60, seconds % 60) : seconds + "s";
        return duration + " · " + step.attempts + (step.attempts == 1 ? " try" : " tries");
    }

    private LinearLayout card(LinearLayout parent, int width, int gap) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(width, -2);
        params.topMargin = dp(gap);
        parent.addView(box, params);
        return box;
    }

    private void divide(LinearLayout box) {
        View rule = new View(activity);
        rule.setBackgroundColor(0x16FFFFFF);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, Math.max(1, dp(1)));
        params.topMargin = params.bottomMargin = dp(8);
        box.addView(rule, params);
    }

    private TextView line(LinearLayout parent, int size, int color, int gap) {
        TextView text = new TextView(activity);
        text.setTextColor(color);
        size(text,size);
        text.setFontFeatureSettings("tnum");
        text.setIncludeFontPadding(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(gap);
        parent.addView(text, params);
        return text;
    }

    private void updateActivity(long now, BattleFeed.Frame frame) {
        SessionStatsHistory.Change day=SessionStats.change(86400000L);
        textIfChanged(spinCount,day==null?"—":String.valueOf(Math.round(day.get(SessionStatsHistory.STOPS))));
        textIfChanged(slotLabel,"Cooldown");
        textIfChanged(countdown,Cooldown.label());
        textIfChanged(slotTime,"");
        boolean managed=AutomationManager.active();
        boolean auto=Control.vgpEnabled();
        boolean paused=AutomationManager.pauseRequested();
        boolean resting=AutomationManager.breaking();
        String status=managed?(paused?"AUTOMATION PAUSED":resting?"SCHEDULED BREAK":"AUTOMATION RUNNING"):
                auto?"AUTOPILOT RUNNING":"SESSION OVERVIEW";
        textIfChanged(sessionTitle,status);
        sessionTitle.setTextColor(paused||resting?0xffffca81:MINT);
        textIfChanged(modeValue,managed?"Automation Manager":auto?"Autopilot":"Manual");
        int cycles=AutomationManager.planCycles();
        textIfChanged(cycle,managed?AutomationManager.currentCycle()+" / "+(cycles<=0?"∞":cycles)+" · "+(AutomationManager.currentCycle()-1)+" finished":"—");
        AutomationManager.ActivityDashboard dashboard = AutomationManager.activityDashboard();
        int currentIndex = dashboard == null ? -1 : dashboard.currentIndex;
        AutomationManager.DashboardStep current = managed && currentIndex >= 0 && currentIndex < dashboard.steps.size() ? dashboard.steps.get(currentIndex) : null;
        currentActivityCard.setVisibility(managed || auto ? View.VISIBLE : View.GONE);
        if (current != null) {
            textIfChanged(currentActivityMeta, "Activity " + (currentIndex + 1) + " of " + dashboard.steps.size()
                + " · " + activityTimeAndTries(current));
            textIfChanged(currentActivityTitle, current.title);
        } else {
            textIfChanged(currentActivityMeta, "");
            textIfChanged(currentActivityTitle, managed ? "Automation Manager" : "Autopilot");
        }
        currentActivityMeta.setVisibility(current == null ? View.GONE : View.VISIBLE);
        textIfChanged(action, managed ? AutomationManager.liveActivityDetail() : Control.vgpStatus());
        textIfChanged(planned,managed?AutomationManager.nextActivityTitle():"—");
        textIfChanged(pilot,auto?"On":"Off");
        MotionEngine.RouteProgress route=Control.engine.routeProgress();
        String movement=paused?"Paused":Control.engine.walking?"Walking":"Stationary";
        if(route.active){
            double speed=Control.engine.speedKmh;
            movement+=String.format(Locale.US," · %,.0f m",route.remainingMeters);
            if(speed>0)movement+=" · ~"+formatElapsed((long)(3600*route.remainingMeters/speed));
        }
        textIfChanged(travel,movement);
        actionControls.setVisibility(managed?View.VISIBLE:View.GONE);
        textIfChanged(pauseAction,paused?"Resume":"Pause");
        skipAction.setEnabled(AutomationManager.canSkip());
        skipAction.setAlpha(skipAction.isEnabled()?1f:.45f);
        int lanes=Control.vgpRunningLanes();
        textIfChanged(catchValue,(lanes&1)!=0?"Active":"Idle");
        textIfChanged(spinValue,(lanes&2)!=0?"Active":"Idle");
        catchValue.setTextColor((lanes&1)!=0?MINT:SOFT);
        spinValue.setTextColor((lanes&2)!=0?MINT:SOFT);
        updateBoosts();
        updateStock();
        updateActivityRows(dashboard);
        String accounts = AutomationManagerMultiAccount.activityAccounts();
        textIfChanged(activityAccounts, accounts);
        activityAccounts.setVisibility(accounts.isEmpty() ? View.GONE : View.VISIBLE);
        textIfChanged(recent, AutomationManager.recentActivity());
        String summary="";
        boolean showScanner=AutomationManager.active()?ShinyScanner.managed():ShinyScanner.enabled();
        boolean showSniper=ShundoSniper.active()||ShundoSniper.overlayShown();
        shinyCard.setVisibility(showScanner||showSniper?View.VISIBLE:View.GONE);
        sniperBox.setVisibility(showSniper?View.VISIBLE:View.GONE);
        sniperDivider.setVisibility(showSniper?View.VISIBLE:View.GONE);
        if(showSniper){
            boolean sniperOn=ShundoSniper.active();
            sniperDot.setBackground(SettingsUi.rounded(activity,sniperOn?MINT:0xFF8A8F98,4));
            sniperToggle.setVisibility(managed?View.GONE:View.VISIBLE);
            if(!managed){
                textIfChanged(sniperToggle,sniperOn?"Stop":"Start");
                sniperToggle.setTextColor(sniperOn?WHITE:Color.WHITE);
                sniperToggle.setBackground(SettingsUi.rounded(activity,sniperOn?0x22808080:MINT,13));
            }
            textIfChanged(sniperStep,ShundoSniper.overlayStep());
            textIfChanged(sniperScope,sniperCumulative?"Σ":"◷");
            sniperScope.setTextColor(sniperCumulative?MINT:SOFT);
            sniperScope.setBackground(SettingsUi.rounded(activity,0x22808080,15));
            sniperScope.setContentDescription(sniperCumulative
                ?"Cumulative Sniper activity. Switch to this session"
                :"This session's Sniper activity. Switch to cumulative");
            int[] sc=sniperCumulative?ShundoSniper.overlayCumulativeCounts():ShundoSniper.overlayCounts();
            for(int i=0;i<sniperNumbers.length&&i<sc.length;i++){
                textIfChanged(sniperNumbers[i],ShundoOverlay.compact(sc[i]));
                boolean hit=(i==2||i==3)&&sc[i]>0;
                sniperNumbers[i].setTextColor(hit?GOLD:WHITE);
            }
        }
        if(showScanner||showSniper){
            String[] scan=ShinyScanner.dashboard();
            for(int i=0;i<scan.length;i++)textIfChanged(shinyStats[i],scan[i]);
            shinyNote.setVisibility(showScanner?View.VISIBLE:View.GONE);
        }
        updateDefenders(AutoGym.preferences().maintainFiveDefenders?5:0);
        if(resumeWalk!=null)resumeWalk.setVisibility(map!=null && map.getVisibility()==View.VISIBLE
            && PowerMapView.canWalkHere() && MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
        if(map!=null){
            if(AutoGym.running())summary+="\n"+AutoGym.status();
            if(AutoRaid.running())summary+="\n"+AutoRaid.status();
            if(frame!=null)summary+="\n"+frame.activityLabel();
            int radius=managed?AutomationManager.autoAreaCatchRadiusM():Control.areaCatch();
            String catching=showScanner||paused?"Paused":radius>0?radius+" m":"Off";
            int spin=AutomationManager.autoAreaSpinRadiusM();
            String spinning=paused?"Paused":managed?(spin>0?spin+" m":"Off"):(Control.radiusSpin()?"On":"Off");
            summary+="\nArea Catch · "+catching+"    Area Spin · "+spinning;
        }
        managerInfo.setVisibility(summary.isEmpty()?View.GONE:View.VISIBLE);
        textIfChanged(managerInfo,summary.trim());
        restart.setVisibility(View.GONE);
    }

    private void updateDefenders(int target){
        DefenderGoal.Display d=AutoGym.defenderDisplay();
        textIfChanged(defenderCount,d.count<0?"Roster unavailable":d.count==0?"No Pokémon defending":d.count+(target>0?" / "+target:"")+" Pokémon");
        textIfChanged(defenderCoins,d.earned<0?"Waiting for Today data":
            d.earned==DefenderGoal.CAP?"50 / 50 · Daily cap reached":
            d.total<0?d.earned+" earned today":d.earned+" earned · "+d.total+"/50 projected");
        defenderRows.setVisibility(d.count>0?View.VISIBLE:View.GONE);
        if(d.count<=0)return;
        org.json.JSONObject table=PokemonSpeciesDialog.readNames(activity);
        while(defenderRows.getChildCount()>d.count)defenderRows.removeViewAt(d.count);
        for(int i=0;i<d.count;i++){
            if(i==defenderRows.getChildCount()){
                LinearLayout row=new LinearLayout(activity);
                row.setGravity(Gravity.CENTER_VERTICAL);
                LinearLayout.LayoutParams params=new LinearLayout.LayoutParams(-1,-2);
                params.topMargin=dp(6);
                defenderRows.addView(row,params);
                TextView label=line(row,13,SOFT,0);
                label.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1));
                label.setSingleLine(true);
                label.setEllipsize(android.text.TextUtils.TruncateAt.END);
                label.setPadding(0,0,dp(8),0);
                line(row,13,WHITE,0);
            }
            LinearLayout row=(LinearLayout)defenderRows.getChildAt(i);
            int dex=d.species[i];
            String name=dex<=0?"Defender "+(i+1):table==null?"#"+dex:table.optString(""+dex,"#"+dex);
            textIfChanged((TextView)row.getChildAt(0),name);
            String timing=d.durations[i];
            if(i<d.coins.length&&d.coins[i]>=0){
                timing+=" · ~"+d.coins[i]+(d.coins[i]==1?" coin":" coins");
            }
            textIfChanged((TextView)row.getChildAt(1),timing);
        }
    }

    private static CharSequence clockText(String value){
        int boundary=value.indexOf("  ");
        if(boundary<0)return value;
        String time=value.substring(boundary+2);
        int date=time.indexOf(" · ");
        String label=value.substring(0,boundary)+(date<0?"":time.substring(date));
        android.text.SpannableString text=new android.text.SpannableString(label+"\n"+(date<0?time:time.substring(0,date)));
        text.setSpan(new android.text.style.RelativeSizeSpan(.66f),0,label.length(),33);
        text.setSpan(new android.text.style.ForegroundColorSpan(SOFT),0,label.length(),33);
        return text;
    }
    private void updateStock(){
        if(Control.aodUltraLow()&&bagItemsContainer!=null
                &&((View)bagItemsContainer.getParent()).getVisibility()==View.GONE)return;
        Control.BagStock bag=Control.bagStock();
        int total=bag.total,capacity=bag.capacity;
        boolean known=total>=0&&capacity>0;
        textIfChanged(freeSpace,known?String.valueOf(Math.max(0,capacity-total)):"—");
        long age=bag.ageSeconds();
        String stale=age<0?" · Last known":age<STOCK_STALE_SECONDS?"":" · "+formatElapsed(age*1000L)+" ago";
        textIfChanged(bagValue,known?total+" / "+capacity+stale:"Refreshing…");
        long ballsAge=bag.ballsAgeSeconds();
        boolean ballsFresh=ballsAge>=0&&ballsAge<STOCK_STALE_SECONDS;
        long catalogAge=Control.dashboardCatalogAge();
        boolean catalogFresh=catalogAge>=0&&catalogAge<STOCK_STALE_SECONDS;
        for(int i=0;i<3;i++){
            int live=ballsFresh?bag.ballCount(i):-1;
            textIfChanged(ballValues[i],live>=0?String.valueOf(live):catalogFresh?String.valueOf(Control.berryCount(i+1)):"—");
        }
        updateBagItems(bag,catalogFresh);
    }

    private void updateBagItems(Control.BagStock bag,boolean catalogFresh){
        if(bagItemsContainer==null)return;
        long itemsAge=bag.itemsAgeSeconds();
        boolean itemsFresh=itemsAge>=0&&itemsAge<STOCK_STALE_SECONDS;
        java.util.List<Control.BagItem> source;
        boolean stale=false;
        if(itemsFresh){
            source=bag.items;
        }else if(catalogFresh){
            source=parseCatalogItems(Control.itemCatalog());
        }else if(!bag.items.isEmpty()){
            source=bag.items;
            stale=true;
        }else{
            source=java.util.Collections.emptyList();
        }
        StringBuilder keyBuilder=new StringBuilder(stale?"S|":"F|");
        for(Control.BagItem item:source){
            if(!isDisplayableBagItem(item))continue;
            keyBuilder.append(item.id).append(':').append(item.count).append(';');
        }
        String key=keyBuilder.toString();
        if(key.equals(lastBagItemsKey))return;
        lastBagItemsKey=key;
        bagItemsContainer.removeAllViews();
        if(source.isEmpty()){
            TextView waiting=line(bagItemsContainer,compact?11:12,SOFT,4);
            waiting.setText("Waiting for full item list…");
            return;
        }
        java.util.List<java.util.List<Control.BagItem>> grouped=new java.util.ArrayList<>(SmartItems.GROUP_NAMES.length);
        for(int g=0;g<SmartItems.GROUP_NAMES.length;g++)grouped.add(new java.util.ArrayList<>());
        for(Control.BagItem item:source){
            if(!isDisplayableBagItem(item))continue;
            int g=SmartItems.groupOf(item.id);
            if(g<0||g>=grouped.size())g=SmartItems.GROUP_OTHER;
            grouped.get(g).add(item);
        }
        int rowGap=dp(3);
        int valueColor=stale?SOFT:WHITE;
        for(int g=0;g<grouped.size();g++){
            java.util.List<Control.BagItem> group=grouped.get(g);
            if(group.isEmpty())continue;
            group.sort((a,b)->Integer.compare(a.id,b.id));
            int subtotal=0;
            for(Control.BagItem item:group)subtotal+=item.count;
            TextView heading=line(bagItemsContainer,10,MINT,8);
            heading.setTypeface(Typeface.DEFAULT_BOLD);
            heading.setLetterSpacing(.04f);
            heading.setText(SmartItems.GROUP_NAMES[g].toUpperCase(Locale.US)+" · "+subtotal);
            for(Control.BagItem item:group){
                TextView row=statRow(bagItemsContainer,SmartItems.displayName(item.id,item.name),valueColor,false,rowGap);
                row.setText(String.valueOf(item.count));
            }
        }
    }

    private static boolean isDisplayableBagItem(Control.BagItem item){
        if(item==null||item.id<=3||item.count<=0)return false;
        switch(item.id){
            case 801:  // Special Camera
            case 804:  // Soft Sfida (internal GO Plus+ flag)
            case 901:  // Incubator Basic Unlimited
            case 1506: // Max Particles (Mp)
                return false;
            default:
                break;
        }
        return !item.name.startsWith("Event Pass Point");
    }

    private static java.util.List<Control.BagItem> parseCatalogItems(String catalog){
        if(catalog==null||catalog.isEmpty())return java.util.Collections.emptyList();
        java.util.List<Control.BagItem> out=new java.util.ArrayList<>();
        for(String row:catalog.split("\n")){
            String[] bits=row.split("\\|",-1);
            if(bits.length!=3)continue;
            try{
                int id=Integer.parseInt(bits[0].trim());
                int count=Integer.parseInt(bits[2].trim());
                if(id>0&&count>0)out.add(new Control.BagItem(id,bits[1].trim(),count));
            }catch(NumberFormatException ignored){}
        }
        return out;
    }

    private TextView statRow(LinearLayout parent, String label, int valueColor, boolean boldLabel, int topMarginDp) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = topMarginDp;
        TextView name = new TextView(activity);
        name.setText(label);
        size(name,compact?11:12);
        name.setTextColor(boldLabel ? 0xFFA8A8A8 : SOFT);
        if (boldLabel) name.setTypeface(Typeface.DEFAULT_BOLD);
        name.setSingleLine(true);
        name.setEllipsize(android.text.TextUtils.TruncateAt.END);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = new TextView(activity);
        size(value,compact?11:12);
        value.setTextColor(valueColor);
        value.setTypeface(Typeface.DEFAULT);
        value.setFontFeatureSettings("tnum");
        value.setGravity(Gravity.END);
        value.setSingleLine(true);
        value.setEllipsize(android.text.TextUtils.TruncateAt.END);
        value.setIncludeFontPadding(false);
        name.setIncludeFontPadding(false);
        row.setBaselineAligned(false);
        row.setGravity(Gravity.TOP);
        row.addView(value,new LinearLayout.LayoutParams(0,-2,1.25f));
        parent.addView(row, rowParams);
        return value;
    }

    private void updateDisplayAndSchedule() {
        handler.removeCallbacks(refreshTick);
        if (!showing || closed) return;
        try {
            refreshDashboard();
        } catch (RuntimeException error) {
            android.util.Log.w("PGRazor","AOD refresh failed",error);
        } finally {
            if(showing&&!closed&&!inSettings)handler.postDelayed(refreshTick, REFRESH_MS);
        }
    }

    private void refreshDashboard(){
        followSystemBrightness();
        if(archivePage!=null&&!AodArchive.verified(sessionAccount))closeHistoryPages();
        AodArchive.tick();
        AutomationManager.DashboardSession current=AutomationManager.dashboardSession();
        if(!sessionAccount.equals(AccountProfiles.currentId()) || (current!=null && current!=run)){
            closeHistoryPages();
            captureBaseline(System.currentTimeMillis());
        }
        AutoGym.requestToday();
        Control.requestItemCatalog();
        long nowMs = System.currentTimeMillis();
        long now = android.os.SystemClock.elapsedRealtime();
        if(baselineValues==null)
            baselineValues=!detachedBaseline && run!=null && sessionAccount.equals(run.account) && run.baseline!=null
                ?run.baseline:SessionStats.snapshotLatest();
        AodCatches.Notice caught=Control.aodCatches.current(now);
        updatePureBlackClock(nowMs);
        // Keep observations live behind the clock. Back to AMOLED refreshes the views.
        if(pureBlack){
            if(pureBlackControls.getVisibility()==View.VISIBLE)refreshPureBlackRotation();
            boolean battleActive=Control.aodBattles.active(now);
            if(map!=null&&!battleActive)map.observe();
            updateLevel(now,false);
            return;
        }
        String pair=LocalTimeClock.pair(Control.locationKnown(),Control.engine.latitude,
            Control.engine.longitude,nowMs,DateFormat.is24HourFormat(activity),Locale.getDefault());
        int splitAt=pair.indexOf('\n');
        String game=pair.substring(0,splitAt).trim(),device=pair.substring(splitAt+1).trim();
        textIfChanged(clocks,clockText(deviceFirst?device:game));
        textIfChanged(secondClock,clockText(deviceFirst?game:device));
        BattleFeed.Frame frame=Control.aodBattles.frame(now);
        if(map!=null){
            if(frame==null){
                battlePanel.setVisibility(View.GONE);
                map.setVisibility(View.VISIBLE);
                map.refresh();
            }else{
                if(battlePanel.getVisibility()!=View.VISIBLE)battlePanel.scrollTo(0,0);
                battlePanel.render(frame,Control.aodUltraLow());
                battlePanel.setVisibility(View.VISIBLE);
                map.setVisibility(View.GONE);
            }
        }
        textIfChanged(catchNotice,caught==null?"":caught.label(PokemonSpeciesDialog.readNames(activity)));
        updateSessionStatsRows(nowMs);
        updateSnapshotVisitTiming();
        refreshCatchHistory();
        updateLevel(now,true);
        updateActivity(nowMs,frame);
    }

    // No animation or continuous drawing. Only the changed fill is invalidated.
    private final class XpBar extends View {
        private final Paint paint=new Paint();
        private float fraction=-1;
        XpBar(){super(activity);setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);}
        void fraction(float value){
            if(Float.compare(fraction,value)==0)return;
            fraction=value;invalidate();
        }
        @Override protected void onDraw(Canvas canvas){
            float radius=getHeight()/2f;
            paint.setColor(0xFF242424);
            canvas.drawRoundRect(0,0,getWidth(),getHeight(),radius,radius,paint);
            if(fraction>0){
                paint.setColor(0xFF4A9B80);
                canvas.drawRoundRect(0,0,getWidth()*fraction,getHeight(),radius,radius,paint);
            }
        }
    }
    private static void textIfChanged(TextView view,CharSequence text){
        if(!android.text.TextUtils.equals(text,view.getText()))view.setText(text);
    }
    private void updateLevel(long now, boolean visible){
        if(levelBar==null)return;
        TrainerXpProgress p=SessionStats.trainerProgress();
        String account=AccountProfiles.currentId();
        if(p==null||!xpAccount.equals(account)){
            xpAccount=account;previousXp=-1;gain=0;gainUntil=0;
        }
        if(p==null){
            if(!visible)return;
            textIfChanged(levelTitle,"Trainer level · —");
            textIfChanged(levelNumbers,"Waiting for game data");
            textIfChanged(xpGain,"");
            levelBar.fraction(0);
            return;
        }
        if(previousXp>=0&&p.totalXp>previousXp){
            long delta=p.totalXp-previousXp;
            gain=now<gainUntil?gain+delta:delta;
            gainUntil=now+5000;
        }else if(previousXp>=0&&p.totalXp<previousXp){gain=0;gainUntil=0;}
        previousXp=p.totalXp;
        if(!visible)return;
        textIfChanged(levelTitle,"Trainer level "+p.level);
        textIfChanged(xpGain,now<gainUntil?String.format(Locale.US,"+%,d XP",gain):"");
        textIfChanged(levelNumbers,p.max?String.format(Locale.US,"Max level · %,d XP",p.totalXp):
            String.format(Locale.US,"%,d / %,d XP",p.current,p.required));
        levelBar.fraction(p.fraction());
    }

    private void updateSessionStatsRows(long nowMs) {
        if (sessionVal == null) return;
        if (sessionAccountLabel != null) {
            textIfChanged(sessionAccountLabel, "Account · " + AodSessionSnapshots.accountDisplayName(sessionAccount));
        }
        long playElapsed = AutomationManagerMultiAccount.playElapsedMs(sessionAccount);
        String elapsed = formatElapsed(playElapsed >= 0L ? playElapsed : Math.max(0L, nowMs - sessionActivatedAtMs));
        textIfChanged(sessionVal, elapsed);
        SessionStatsHistory.Change change=SessionStats.since(baselineValues);
        if(change==null){
            sessionCatchTotal=0;
            setStatValues("—","—","—","—","—");
            return;
        }
        long xp = Math.max(0L, Math.round(change.get(SessionStatsHistory.XP)));
        // The wallet can still be settling catches from the previous session.
        long dust = Math.round(change.get(SessionStatsHistory.DUST));
        long caught = Math.max(0L, Math.round(change.get(SessionStatsHistory.CAUGHT)));
        sessionCatchTotal=caught;
        long stops = Math.max(0L, Math.round(change.get(SessionStatsHistory.STOPS)));
        double km = Math.max(0.0, change.get(SessionStatsHistory.KM));
        setStatValues(
                String.format(Locale.US, "+%,d", xp),
                String.format(Locale.US, "+%,d", dust),
                String.format(Locale.US, "%,d", caught),
                String.format(Locale.US, "%,d", stops),
                String.format(Locale.US, "%.1f km", km));

    }

    private void setStatValues(String xp, String dust, String caught, String stops, String km) {
        if (xpVal != null) textIfChanged(xpVal, xp);
        if (dustVal != null) textIfChanged(dustVal, dust);
        if (caughtVal != null) {
            String shown=Control.aodCatches.size()>sessionCatchTotal?
                String.format(Locale.US,"%,d",Control.aodCatches.size()):caught;
            textIfChanged(caughtVal,shown);
            ((View)caughtVal.getParent()).setContentDescription("Caught "+shown+". Open catches and fled Pokémon");
        }
        if (stopsVal != null) textIfChanged(stopsVal, stops);
        if (kmVal != null) textIfChanged(kmVal, km);
    }

    private static String formatElapsed(long elapsedMs) {
        long totalSec = elapsedMs / 1000L;
        long h = totalSec / 3600L;
        long m = (totalSec % 3600L) / 60L;
        long s = totalSec % 60L;
        if (h > 0) return h + "h " + m + "m";
        if (m > 0) return m + "m " + s + "s";
        return s + "s";
    }

    private float gameBrightness=-1f;
    // Unity may set a window override again after focus changes. Leave system settings untouched.
    private void followSystemBrightness(){
        Window game=activity.getWindow();
        if(game==null)return;
        android.view.WindowManager.LayoutParams attrs=game.getAttributes();
        if(attrs.screenBrightness>=0){
            gameBrightness=attrs.screenBrightness;
            attrs.screenBrightness=android.view.WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE;
            game.setAttributes(attrs);
        }
    }
    private void showPureBlack() {
        pureBlack=true;
        pureBlackClockMinute=Long.MIN_VALUE;
        dashboardView.setVisibility(View.GONE);
        if (pureBlackOverlay != null) {
            pureBlackOverlay.setVisibility(View.VISIBLE);
            updatePureBlackClock(System.currentTimeMillis());
            return;
        }
        FrameLayout overlay = new FrameLayout(activity);
        overlay.setBackgroundColor(Color.BLACK);
        overlay.setClickable(true);
        overlay.setFocusable(true);
        overlay.setContentDescription("Pure black clock screen. Tap anywhere to show controls.");
        overlay.setOnClickListener(v -> revealPureBlackControls());

        LinearLayout centerClock = new LinearLayout(activity);
        centerClock.setOrientation(LinearLayout.VERTICAL);
        centerClock.setGravity(Gravity.CENTER);
        pureBlackTime = new TextView(activity);
        pureBlackTime.setTextColor(0xFFD4D8DC);
        pureBlackTime.setTypeface(Typeface.create("sans-serif-light", 0));
        pureBlackTime.setFontFeatureSettings("tnum");
        size(pureBlackTime, 56);
        pureBlackTime.setGravity(Gravity.CENTER);
        centerClock.addView(pureBlackTime, new LinearLayout.LayoutParams(-2, -2));

        pureBlackDate = new TextView(activity);
        pureBlackDate.setTextColor(SOFT);
        pureBlackDate.setTypeface(Theme.medium());
        size(pureBlackDate, 16);
        pureBlackDate.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams dateLp = new LinearLayout.LayoutParams(-2, -2);
        dateLp.topMargin = dp(6);
        centerClock.addView(pureBlackDate, dateLp);

        overlay.addView(centerClock, new FrameLayout.LayoutParams(-2, -2, Gravity.CENTER));

        LinearLayout bar = new LinearLayout(activity);
        bar.setOrientation(LinearLayout.HORIZONTAL);
        bar.setGravity(Gravity.CENTER_VERTICAL);
        bar.setPadding(dp(8), dp(6), dp(8), dp(6));
        bar.setBackground(Theme.shape(activity, 0xFF101514, 0xFF202927, 28));

        Button backBtn = new Button(activity);
        backBtn.setAllCaps(false);
        backBtn.setText("Back to AMOLED");
        size(backBtn, 13);
        backBtn.setTextColor(MINT);
        backBtn.setBackground(Theme.shape(activity, 0xFF10241F, 0xFF29493F, 20));
        backBtn.setPadding(dp(16), 0, dp(16), 0);
        backBtn.setOnClickListener(v -> {
            Control.setPureBlackAod(false);
            hidePureBlack();
            updateDisplayAndSchedule();
        });
        bar.addView(backBtn, new LinearLayout.LayoutParams(-2, dp(42)));

        View spacer = new View(activity);
        bar.addView(spacer, new LinearLayout.LayoutParams(dp(8), 1));

        Button returnBtn = new Button(activity);
        returnBtn.setAllCaps(false);
        returnBtn.setText("Return to game");
        size(returnBtn, 13);
        returnBtn.setTextColor(WHITE);
        returnBtn.setBackground(Theme.shape(activity, 0xFF1A1D20, 0xFF2D3338, 20));
        returnBtn.setPadding(dp(16), 0, dp(16), 0);
        returnBtn.setOnClickListener(v -> returnToGame());
        bar.addView(returnBtn, new LinearLayout.LayoutParams(-2, dp(42)));

        LinearLayout controls = new LinearLayout(activity);
        controls.setOrientation(LinearLayout.VERTICAL);
        controls.setGravity(Gravity.CENTER_HORIZONTAL);
        controls.setPadding(dp(16), 0, dp(16), 0);
        controls.setVisibility(View.GONE);
        controls.setAlpha(0f);
        pureBlackRotation = new TextView(activity);
        pureBlackRotation.setGravity(Gravity.CENTER);
        pureBlackRotation.setTextColor(WHITE);
        size(pureBlackRotation, 13);
        LinearLayout.LayoutParams statusLp = new LinearLayout.LayoutParams(-2, -2);
        statusLp.bottomMargin = dp(8);
        controls.addView(pureBlackRotation, statusLp);
        controls.addView(bar, new LinearLayout.LayoutParams(-2, -2));

        FrameLayout.LayoutParams barLp = new FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM);
        barLp.bottomMargin = dp(40);
        overlay.addView(controls, barLp);

        pureBlackControls = controls;
        pureBlackOverlay = overlay;
        dashboardHost.addView(overlay, new FrameLayout.LayoutParams(-1, -1));
        updatePureBlackClock(System.currentTimeMillis());
    }

    private void hidePureBlack() {
        pureBlack = false;
        handler.removeCallbacks(hidePureBlackControls);
        if (pureBlackControls != null) {
            pureBlackControls.animate().cancel();
            pureBlackControls.setAlpha(0f);
            pureBlackControls.setVisibility(View.GONE);
        }
        if (pureBlackOverlay != null) {
            pureBlackOverlay.setVisibility(View.GONE);
        }
        if(dashboardView!=null)dashboardView.setVisibility(View.VISIBLE);
    }

    private void clearPureBlack() {
        hidePureBlack();
        pureBlackOverlay = null;
        pureBlackControls = null;
        pureBlackDate = null;
        pureBlackTime = null;
        pureBlackRotation = null;
    }

    private void revealPureBlackControls() {
        if (pureBlackControls == null) return;
        handler.removeCallbacks(hidePureBlackControls);
        pureBlackControls.animate().cancel();
        refreshPureBlackRotation();
        pureBlackControls.setVisibility(View.VISIBLE);
        pureBlackControls.animate().alpha(1f).setDuration(180L).start();
        handler.postDelayed(hidePureBlackControls, 4_000L);
    }

    private void refreshPureBlackRotation() {
        boolean running = AutomationManagerMultiAccount.running();
        pureBlackRotation.setVisibility(running ? View.VISIBLE : View.GONE);
        if (running) textIfChanged(pureBlackRotation, AutomationManagerMultiAccount.status());
    }

    private void updatePureBlackClock(long nowMs) {
        if (!pureBlack || pureBlackTime == null || pureBlackDate == null) return;
        long minute=nowMs/60_000L;
        if(minute==pureBlackClockMinute)return;
        pureBlackClockMinute=minute;
        Date now = new Date(nowMs);
        String timePattern = DateFormat.is24HourFormat(activity) ? "HH:mm" : "h:mm a";
        textIfChanged(pureBlackTime, new SimpleDateFormat(timePattern, Locale.getDefault()).format(now));
        textIfChanged(pureBlackDate, new SimpleDateFormat("EEE, MMM d", Locale.getDefault()).format(now));
    }

    private void returnToGame() {
        Control.setPowerMode(0);
        dismiss();
        if (onReturn != null) onReturn.run();
    }

    private void dismiss() {
        closeHistoryPages();
        clearPureBlack();
        if(gameBrightness>=0){
            Window game=activity.getWindow();
            if(game!=null&&game.getAttributes().screenBrightness<0){
                android.view.WindowManager.LayoutParams attrs=game.getAttributes();
                attrs.screenBrightness=gameBrightness;
                game.setAttributes(attrs);
            }
            gameBrightness=-1f;
        }
        handler.removeCallbacks(refreshTick);
        if(showing){
            if(Control.powerMode()==0 && Control.amoledResetOnReturn()){
                AodArchive.finish(AutomationManager.active());
                Control.aodCatches.reset();
                freshSession=true;
                returnedFromRun=AutomationManager.dashboardSession();
            }else AodArchive.save(false);
            Control.aodBoosts.reset();
        }
        dashboardHost=null;
        dashboardView=null;
        resumeWalk=null;
        inSettings=false;clocks=secondClock=null;catchNotice=null;
        layoutUpdates.clear();
        showing = false;
        Dialog d = dialog;
        dialog = null;
        content = null;
        sessionAccountLabel = null;
        sessionVal = null;
        xpVal = null;
        dustVal = null;
        caughtVal = null;
        stopsVal = null;
        kmVal = null;
        if(freshSession || run==null || run!=AutomationManager.dashboardSession())baselineValues=null;
        if(freshSession){run=null;detachedBaseline=false;}
        battlePanel=null;
        map=null;

        bagItemsContainer=null;
        lastBagItemsKey="";
        levelTitle=levelNumbers=xpGain=null;levelBar=null;
        previousXp=-1;gain=gainUntil=0;xpAccount="";
        spinCount = slotLabel = countdown = slotTime = cycle = action = completed = pilot = restart = null;
        if (d != null) {
            try { d.dismiss(); }
            catch (RuntimeException ignored) {}
        }
    }

    private int dp(float x) {
        return Math.round(x * (dashboardDensity>0?dashboardDensity:activity.getResources().getDisplayMetrics().density));
    }
}
