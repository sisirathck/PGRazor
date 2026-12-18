package dev.pgrazor;

import android.app.Activity;
import android.app.Dialog;
import android.app.AlertDialog;
import android.content.SharedPreferences;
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
import android.widget.SeekBar;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Full-bleed pure-black AMOLED blackout overlay with an Always-On-Display-style clock, date, live
 * current-session stats measured since activating the matte black screen, and an explicit
 * "Return to game" button. Keeps the underlying game resumed while dimming brightness and lowering
 * native render scale ({@link Control#batteryConfig()}) to reduce heat while charging.
 */
final class ScreenBlankOverlay {
    private static final int[][] SHIFT_DP = {
        {0, 0}, {-8, -6}, {8, -6}, {10, 4}, {-10, 6}, {0, 10}, {-6, -10}, {6, 8}
    };
    private static final long REFRESH_MS = 1_000L;

    private final Activity activity;
    private final Runnable onReturn;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private PowerMapView map;
    private Button resumeWalk;
    private Dialog dialog;
    private LinearLayout content;
    private TextView timeView;
    private TextView dateView;
    private TextView sessionVal, xpVal, dustVal, caughtVal, stopsVal, kmVal;
    private TextView spinCount, slotLabel, countdown, slotTime, cycle, action, planned, completed, pilot, restart;
    private TextView levelTitle, levelNumbers, xpGain;
    private XpBar levelBar;
    private long previousXp=-1, gain, gainUntil;
    private String xpAccount="";
    private static final int MINT = 0xFF5ED6AE, SOFT = 0xFFA8A8A8, WHITE = 0xFFEAEAEA;
    private boolean closed;
    private boolean showing;
    private int shiftStep;
    private long lastShiftMinute = -1L;

    private long sessionActivatedAtMs;
    private long baselineAtMs;
    private double[] baselineValues;
    private double baselineDustBalance = -1.0;
    private boolean pendingBaseline;

    private final Runnable refreshTick = this::updateDisplayAndSchedule;

    ScreenBlankOverlay(Activity activity, Runnable onReturn) {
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

    void close() {
        if (closed) return;
        closed = true;
        dismiss();
    }

    static org.json.JSONObject restored;
    void saveBaseline(org.json.JSONObject state) throws org.json.JSONException {
        if(baselineValues!=null&&Control.screenBlankActive()){
            state.put("baseline",SessionStatsHistory.encodeSample(baselineAtMs,baselineValues));
            state.put("started",sessionActivatedAtMs).put("balance",baselineDustBalance);
        }
    }
    private void captureBaseline(long nowMs) {
        org.json.JSONObject state=restored;restored=null;
        if(state!=null){
            long[] at=new long[1];
            double[] values=SessionStatsHistory.decodeSample(state.optString("baseline"),at);
            if(values!=null&&SessionStats.since(at[0],values)!=null){
                baselineAtMs=at[0];baselineValues=values;baselineDustBalance=state.optDouble("balance",-1);
                sessionActivatedAtMs=state.optLong("started",nowMs);pendingBaseline=false;return;
            }
        }
        sessionActivatedAtMs = nowMs;
        baselineAtMs = SessionStats.latestTime();
        baselineValues = SessionStats.snapshotLatest();
        baselineDustBalance = SessionStats.latestBalance();
        pendingBaseline = (baselineValues == null || baselineAtMs <= 0L);
    }

    private void show() {
        if (closed || activity.isFinishing() || activity.isDestroyed()) return;
        dismiss();

        long nowMs = System.currentTimeMillis();
        captureBaseline(nowMs);

        Dialog d = new Dialog(activity, android.R.style.Theme_Black_NoTitleBar_Fullscreen);
        d.requestWindowFeature(Window.FEATURE_NO_TITLE);
        d.setCancelable(false);
        d.setCanceledOnTouchOutside(false);

        FrameLayout root = new FrameLayout(activity);
        root.setBackgroundColor(Color.BLACK);
        root.setClickable(true);
        root.setFocusable(true);
        root.setContentDescription("Matte black screen active; tap Return to game to exit.");

        LinearLayout center = new LinearLayout(activity);
        center.setOrientation(LinearLayout.VERTICAL);
        center.setGravity(Gravity.CENTER_HORIZONTAL);
        boolean split=Control.powerMode()==2;
        int width=activity.getResources().getDisplayMetrics().widthPixels;
        int height=activity.getResources().getDisplayMetrics().heightPixels;
        float u=Math.max(1f,Math.min(width/390f,height/(split?650f:700f)));
        int pad=Math.round(u*(split?10:18));
        center.setPadding(pad,pad,pad,pad);
        LinearLayout stack=new LinearLayout(activity);
        stack.setOrientation(LinearLayout.VERTICAL);
        FrameLayout.LayoutParams stackParams=new FrameLayout.LayoutParams(-1,-1);
        stackParams.topMargin=dp(44);
        root.addView(stack,stackParams);
        LinearLayout tools=new LinearLayout(activity);
        tools.setGravity(Gravity.CENTER_VERTICAL);
        FrameLayout.LayoutParams toolsParams=new FrameLayout.LayoutParams(-2,dp(44),Gravity.TOP|Gravity.END);
        toolsParams.rightMargin=dp(8);
        root.addView(tools,toolsParams);
        Button brightness=new Button(activity);
        brightness.setText("☼");brightness.setContentDescription("AOD brightness");
        brightness.setMinWidth(0);brightness.setMinimumWidth(0);brightness.setPadding(dp(8),0,dp(8),0);
        brightness.setBackgroundColor(Color.BLACK);brightness.setTextColor(SOFT);
        tools.addView(brightness,new LinearLayout.LayoutParams(dp(44),-1));
        brightness.setOnClickListener(v->showBrightness());
        Button switchView=new Button(activity);
        switchView.setText(split?"▤  Text":"▧  Map");
        switchView.setAllCaps(false);
        switchView.setTextColor(WHITE);
        switchView.setTextSize(18);
        switchView.setContentDescription(split?"Switch to text AOD":"Switch to map AOD");
        tools.addView(switchView,new LinearLayout.LayoutParams(dp(108),-1));
        switchView.setOnClickListener(v->switchMode(split?3:2));
        if(split){
            map=new PowerMapView(activity);
            stack.addView(map,new LinearLayout.LayoutParams(-1,0,1));
        }
        TextView time=line(center,40,WHITE,0);
        time.setGravity(Gravity.CENTER);
        time.setTypeface(Typeface.create("sans-serif-light",Typeface.NORMAL));
        TextView date=line(center,14,SOFT,0);
        if(split){time.setVisibility(View.GONE);date.setVisibility(View.GONE);}
        LinearLayout statsBox=card(center,-1,split?0:16);
        LinearLayout left=statsBox,right=statsBox;
        if(split){
            statsBox.setOrientation(LinearLayout.HORIZONTAL);
            left=new LinearLayout(activity);right=new LinearLayout(activity);
            left.setOrientation(LinearLayout.VERTICAL);right.setOrientation(LinearLayout.VERTICAL);
            left.setPadding(0,0,pad,0);right.setPadding(pad,0,0,0);
            statsBox.addView(left,new LinearLayout.LayoutParams(0,-2,1));
            statsBox.addView(right,new LinearLayout.LayoutParams(0,-2,1));
        }
        int gap=split?3:10;
        TextView sVal=statRow(left,split?"Session":"Current session",WHITE,true,0);
        TextView xVal=statRow(left,split?"XP":"XP gained",MINT,false,dp(gap));
        TextView dVal=statRow(left,split?"Stardust":"Stardust gained",MINT,false,dp(gap));
        TextView cVal=statRow(right,split?"Caught":"Pokémon caught",WHITE,false,split?0:dp(gap));
        TextView pVal=statRow(right,split?"Stops":"PokéStops visited",WHITE,false,dp(gap));
        TextView kVal=statRow(right,split?"Walked":"Distance walked",WHITE,false,dp(gap));
        LinearLayout levelBox=card(center,-1,split?5:10);
        LinearLayout levelRow=new LinearLayout(activity);
        levelRow.setGravity(Gravity.CENTER_VERTICAL);
        levelBox.addView(levelRow,new LinearLayout.LayoutParams(-1,-2));
        levelTitle=new TextView(activity);
        levelTitle.setTextColor(SOFT);
        levelTitle.setTextSize(14);
        levelRow.addView(levelTitle,new LinearLayout.LayoutParams(0,-2,1));
        xpGain=new TextView(activity);
        xpGain.setTextColor(MINT);
        xpGain.setTextSize(14);
        xpGain.setFontFeatureSettings("tnum");
        levelRow.addView(xpGain,new LinearLayout.LayoutParams(-2,-2));
        levelBar=new XpBar();
        LinearLayout.LayoutParams barParams=new LinearLayout.LayoutParams(-1,Math.max(1,dp(4)));
        barParams.topMargin=dp(6);
        levelBox.addView(levelBar,barParams);
        levelNumbers=line(levelBox,12,SOFT,4);
        LinearLayout live=card(center,-1,split?5:14);
        spinCount=statRow(live,"PokéStops · 24h",WHITE,true,0);
        LinearLayout timing=new LinearLayout(activity);
        timing.setGravity(Gravity.CENTER_VERTICAL);
        live.addView(timing,new LinearLayout.LayoutParams(-1,-2));
        slotLabel=line(timing,13,SOFT,4);
        countdown=line(timing,20,MINT,4);
        countdown.setGravity(Gravity.END);
        countdown.setLayoutParams(new LinearLayout.LayoutParams(0,-2,1f));
        slotTime=line(timing,13,SOFT,4);
        slotTime.setPadding(pad,0,0,0);
        divide(live);
        cycle=statRow(live,"Current activity",SOFT,true,0);
        action=line(live,15,WHITE,4);
        planned=statRow(live,"Next planned",SOFT,false,dp(gap));
        completed=statRow(live,"Completed",WHITE,false,dp(gap));
        pilot=statRow(live,"Autopilot",SOFT,false,dp(gap));
        restart=line(live,13,SOFT,4);
        if(split){
            statsBox.setPadding(pad,pad,pad,pad);
            live.setPadding(pad,pad,pad,pad);
        }
        Button returnBtn = new Button(activity);
        returnBtn.setText("Return to game");
        returnBtn.setAllCaps(false);
        returnBtn.setTextSize(14);
        returnBtn.setTypeface(Typeface.DEFAULT_BOLD);
        returnBtn.setTextColor(0xFFE6E6E6);
        returnBtn.setMinHeight(dp(46));
        returnBtn.setPadding(dp(30), dp(10), dp(30), dp(10));
        GradientDrawable btnBg = new GradientDrawable();
        btnBg.setColor(0x0EFFFFFF);
        btnBg.setStroke(Math.max(1, dp(1)), 0x2EFFFFFF);
        btnBg.setCornerRadius(dp(23));
        returnBtn.setBackground(btnBg);
        returnBtn.setOnClickListener(v -> {
            Control.setScreenBlankActive(false);
            dismiss();
            if (onReturn != null) onReturn.run();
        });
        LinearLayout.LayoutParams btnParams = new LinearLayout.LayoutParams(-2, -2);
        enlarge(center,u*(split?0.94f:1.14f));
        time.setTextSize(0,48*u);
        countdown.setTextSize(0,(split?18:22)*u);
        returnBtn.setTextSize(0,15*u);
        btnParams.topMargin=split?0:pad;
        android.widget.ScrollView scroll=new android.widget.ScrollView(activity);
        scroll.setFillViewport(true);
        scroll.addView(center,new FrameLayout.LayoutParams(-1,-2));
        if(split){
            LinearLayout lower=new LinearLayout(activity);
            lower.setGravity(Gravity.CENTER_HORIZONTAL);
            lower.setOrientation(LinearLayout.VERTICAL);
            stack.addView(lower,new LinearLayout.LayoutParams(-1,0,1));
            lower.addView(scroll,new LinearLayout.LayoutParams(-1,0,1));
            resumeWalk=new Button(activity);resumeWalk.setAllCaps(false);resumeWalk.setText("Resume AutoWalk");
            resumeWalk.setVisibility(MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
            resumeWalk.setOnClickListener(v->{try{MapWalkDetour.resume();}
                catch(IllegalArgumentException e){android.widget.Toast.makeText(activity,e.getMessage(),0).show();}
                resumeWalk.setVisibility(MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
            });
            lower.addView(resumeWalk,new LinearLayout.LayoutParams(-2,-2));
            lower.addView(returnBtn,btnParams);
        }else{
            center.setGravity(Gravity.CENTER);
            center.addView(returnBtn,btnParams);
            stack.addView(scroll,new LinearLayout.LayoutParams(-1,-1));
        }
        d.setContentView(root, new ViewGroup.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT));

        Window window = d.getWindow();
        if (window != null) {
            ProximityPocketMode.configureBlackoutWindow(d, window);
            applyBrightness(window,brightnessPrefs().getInt("percent",5));
        }

        this.dialog = d;
        this.content = center;
        this.timeView = time;
        this.dateView = date;
        this.sessionVal = sVal;
        this.xpVal = xVal;
        this.dustVal = dVal;
        this.caughtVal = cVal;
        this.stopsVal = pVal;
        this.kmVal = kVal;
        this.showing = true;
        this.shiftStep = 0;
        this.lastShiftMinute = -1L;

        updateDisplayAndSchedule();
        d.show();
        if (window != null) {
            ProximityPocketMode.hideSystemBars(window);
        }
    }

    private SharedPreferences brightnessPrefs(){
        return activity.getSharedPreferences("aod-display",0);
    }
    private void applyBrightness(Window window,int percent){
        if(window==null)return;
        android.view.WindowManager.LayoutParams attrs=window.getAttributes();
        attrs.screenBrightness=percent<0?-1f:Math.max(1,Math.min(100,percent))/100f;
        window.setAttributes(attrs);
    }
    private void showBrightness(){
        LinearLayout box=new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(20),dp(12),dp(20),dp(12));
        TextView value=new TextView(activity);box.addView(value);
        SeekBar slider=new SeekBar(activity);box.addView(slider);
        int saved=brightnessPrefs().getInt("percent",5);
        slider.setMax(99);slider.setProgress(saved<0?49:Math.max(0,saved-1));
        value.setText(saved<0?"System brightness":saved+"%");
        slider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener(){
            public void onStartTrackingTouch(SeekBar b){}
            public void onStopTrackingTouch(SeekBar b){}
            public void onProgressChanged(SeekBar b,int progress,boolean user){
                if(!user)return;
                int percent=progress+1;value.setText(percent+"%");
                brightnessPrefs().edit().putInt("percent",percent).apply();
                if(dialog!=null)applyBrightness(dialog.getWindow(),percent);
            }
        });
        AlertDialog d=new AlertDialog.Builder(activity).setTitle("AOD brightness").setView(box)
            .setNeutralButton("System default",(w,i)->{
                brightnessPrefs().edit().putInt("percent",-1).apply();
                if(dialog!=null)applyBrightness(dialog.getWindow(),-1);
            }).setPositiveButton("Done",null).create();
        d.show();
    }
    private void switchMode(int mode){
        try{
            org.json.JSONObject state=new org.json.JSONObject();
            saveBaseline(state);restored=state;
        }catch(org.json.JSONException ignored){}
        dismiss();
        Control.setPowerMode(mode);
        show();
    }

    private void enlarge(View view,float unit){
        if(view instanceof TextView){
            TextView label=(TextView)view;
            if(label!=countdown)label.setTextSize(0,Math.max(label.getTextSize(),14*unit));

        }else if(view instanceof ViewGroup){
            ViewGroup group=(ViewGroup)view;
            for(int i=0;i<group.getChildCount();i++)enlarge(group.getChildAt(i),unit);
        }
    }

    private LinearLayout card(LinearLayout parent, int width, int gap) {
        LinearLayout box = new LinearLayout(activity);
        box.setOrientation(LinearLayout.VERTICAL);
        box.setPadding(dp(18), dp(14), dp(18), dp(14));
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(Color.BLACK);
        bg.setStroke(Math.max(1, dp(1)), 0x1EFFFFFF);
        bg.setCornerRadius(dp(16));
        box.setBackground(bg);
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
        text.setTextSize(size);
        text.setFontFeatureSettings("tnum");
        text.setIncludeFontPadding(false);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-2, -2);
        params.topMargin = dp(gap);
        parent.addView(text, params);
        return text;
    }

    private void updateActivity(long now) {
        int limit = SpinCounter.limit();
        SessionStatsHistory.SpinRefreshEstimate estimate = SessionStats.stopsRefreshEstimate(limit - 1);
        long count = estimate == null ? -1 : estimate.currentStops24h;
        spinCount.setText(count < 0 ? "—" : String.format(Locale.US, "%,d / %,d", count, limit));
        slotTime.setText("");
        if (count >= 0 && count < limit) {
            long free = limit - count;
            slotLabel.setText("Available now");
            countdown.setText(String.format(Locale.US, "%,d %s", free, free == 1 ? "spin" : "spins"));
        } else if (estimate != null && estimate.refreshAt > now) {
            long sec = (estimate.refreshAt - now + 999) / 1000;
            slotLabel.setText("Next slot in");
            countdown.setText(String.format(Locale.US,"%02d:%02d:%02d",sec/3600,sec/60%60,sec%60));
            slotTime.setText("≈ " + DateFormat.getTimeFormat(activity).format(new Date(estimate.refreshAt)));
        } else {
            slotLabel.setText("Next slot");
            countdown.setText("Checking…");
        }
        cycle.setText(SpinCooldownCoordinator.held ? "Cycle " + SpinCooldownCoordinator.cycle : "");
        action.setText(SpinCooldownCoordinator.currentAction()+(map==null?"":map.battle()));
        planned.setText(SpinCooldownCoordinator.plannedAction());
        String last = SpinCooldownCoordinator.lastDone;
        if(last.isEmpty())last="—";
        completed.setText(last);
        boolean on = Control.autopilotOn();
        pilot.setText(on ? "On" : "Off");
        pilot.setTextColor(on ? MINT : SOFT);
        String timer = OverlayOptions.restartText(activity).trim();
        restart.setVisibility(timer.isEmpty() ? View.GONE : View.VISIBLE);
        restart.setText(timer);
    }

    private TextView statRow(LinearLayout parent, String label, int valueColor, boolean boldLabel, int topMarginDp) {
        LinearLayout row = new LinearLayout(activity);
        row.setOrientation(LinearLayout.HORIZONTAL);
        row.setGravity(Gravity.CENTER_VERTICAL);
        LinearLayout.LayoutParams rowParams = new LinearLayout.LayoutParams(-1, -2);
        rowParams.topMargin = topMarginDp;
        TextView name = new TextView(activity);
        name.setText(label);
        name.setTextSize(13);
        name.setTextColor(boldLabel ? 0xFFA8A8A8 : 0xFF999999);
        if (boldLabel) name.setTypeface(Typeface.DEFAULT_BOLD);
        row.addView(name, new LinearLayout.LayoutParams(0, -2, 1f));
        TextView value = new TextView(activity);
        value.setTextSize(13);
        value.setTextColor(valueColor);
        value.setTypeface(Typeface.DEFAULT_BOLD);
        value.setFontFeatureSettings("tnum");
        value.setGravity(Gravity.END);
        value.setMaxWidth((int)(activity.getResources().getDisplayMetrics().widthPixels*0.58));
        row.addView(value, new LinearLayout.LayoutParams(-2, -2));
        parent.addView(row, rowParams);
        return value;
    }

    private void updateDisplayAndSchedule() {
        handler.removeCallbacks(refreshTick);
        if (!showing || closed) return;
        long nowMs = System.currentTimeMillis();
        Date now = new Date(nowMs);
        String timePattern = DateFormat.is24HourFormat(activity) ? "HH:mm" : "h:mm a";
        if (timeView != null) {
            timeView.setText(new SimpleDateFormat(timePattern, Locale.getDefault()).format(now));
        }
        if (dateView != null) {
            dateView.setText(new SimpleDateFormat("EEEE, MMM d", Locale.getDefault()).format(now));
        }
        if(map!=null)map.refresh();
        if(resumeWalk!=null)resumeWalk.setVisibility(MapWalkDetour.canResume()?View.VISIBLE:View.GONE);
        updateSessionStatsRows(nowMs);
        updateLevel();
        updateActivity(nowMs);
        long currentMinute = nowMs / 60_000L;
        if (map==null && content != null && currentMinute != lastShiftMinute) {
            lastShiftMinute = currentMinute;
            int[] offset = SHIFT_DP[shiftStep % SHIFT_DP.length];
            content.setTranslationX(dp(offset[0]));
            content.setTranslationY(dp(offset[1]));
            shiftStep = (shiftStep + 1) % SHIFT_DP.length;
        }
        handler.postDelayed(refreshTick, REFRESH_MS);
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
    private static void textIfChanged(TextView view,String text){
        if(!text.contentEquals(view.getText()))view.setText(text);
    }
    private void updateLevel(){
        if(levelBar==null)return;
        TrainerXpProgress p=SessionStats.trainerProgress();
        String account=AccountProfiles.currentId();
        long now=android.os.SystemClock.elapsedRealtime();
        if(p==null||!xpAccount.equals(account)){
            xpAccount=account;previousXp=-1;gain=0;gainUntil=0;
        }
        if(p==null){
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
        textIfChanged(levelTitle,"Trainer level "+p.level);
        textIfChanged(xpGain,now<gainUntil?String.format(Locale.US,"+%,d XP",gain):"");
        textIfChanged(levelNumbers,p.max?String.format(Locale.US,"Max level · %,d XP",p.totalXp):
            String.format(Locale.US,"%,d / %,d XP",p.current,p.required));
        levelBar.fraction(p.fraction());
    }

    private void updateSessionStatsRows(long nowMs) {
        if (sessionVal == null) return;
        String elapsed = formatElapsed(Math.max(0L, nowMs - sessionActivatedAtMs));
        sessionVal.setText(elapsed);
        if (pendingBaseline) {
            long latestAt = SessionStats.latestTime();
            double[] snap = SessionStats.snapshotLatest();
            if (snap != null && latestAt > 0L) {
                baselineAtMs = latestAt;
                baselineValues = snap;
                baselineDustBalance = SessionStats.latestBalance();
                pendingBaseline = false;
            }
        }
        double currentDustBalance = SessionStats.latestBalance();
        if (baselineDustBalance < 0.0 && currentDustBalance >= 0.0) {
            baselineDustBalance = currentDustBalance;
        }
        if (pendingBaseline || baselineValues == null) {
            setStatValues("—", "—", "—", "—", "—");
            return;
        }
        SessionStatsHistory.Change change = SessionStats.since(baselineAtMs, baselineValues);
        if (change == null) {
            double[] snap = SessionStats.snapshotLatest();
            long latestAt = SessionStats.latestTime();
            if (snap != null && latestAt > 0L) {
                baselineAtMs = latestAt;
                baselineValues = snap;
                baselineDustBalance = currentDustBalance;
                change = SessionStats.since(baselineAtMs, baselineValues);
            }
        }
        if (change == null) {
            setStatValues("+0", "+0", "0", "0", "0.0 km");
            return;
        }
        long xp = Math.max(0L, Math.round(change.get(SessionStatsHistory.XP)));
        long dustEarned = Math.max(0L, Math.round(change.get(SessionStatsHistory.DUST)));
        long netDust = (baselineDustBalance >= 0.0 && currentDustBalance >= 0.0)
                ? Math.max(0L, Math.round(currentDustBalance - baselineDustBalance))
                : 0L;
        long dust = Math.max(dustEarned, netDust);
        long caught = Math.max(0L, Math.round(change.get(SessionStatsHistory.CAUGHT)));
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
        if (xpVal != null) xpVal.setText(xp);
        if (dustVal != null) dustVal.setText(dust);
        if (caughtVal != null) caughtVal.setText(caught);
        if (stopsVal != null) stopsVal.setText(stops);
        if (kmVal != null) kmVal.setText(km);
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

    private void dismiss() {
        handler.removeCallbacks(refreshTick);
        showing = false;
        Dialog d = dialog;
        dialog = null;
        content = null;
        timeView = null;
        dateView = null;
        sessionVal = null;
        xpVal = null;
        dustVal = null;
        caughtVal = null;
        stopsVal = null;
        kmVal = null;
        baselineValues = null;
        baselineDustBalance = -1.0;
        map=null;
        resumeWalk=null;
        levelTitle=levelNumbers=xpGain=null;levelBar=null;
        previousXp=-1;gain=gainUntil=0;xpAccount="";
        spinCount = slotLabel = countdown = slotTime = cycle = action = completed = pilot = restart = null;
        if (d != null && d.isShowing()) {
            try { d.dismiss(); }
            catch (RuntimeException ignored) {}
        }
    }

    private int dp(float x) {
        return Math.round(x * activity.getResources().getDisplayMetrics().density);
    }
}
