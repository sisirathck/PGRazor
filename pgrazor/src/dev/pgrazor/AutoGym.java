package dev.pgrazor;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Properties;
import org.json.JSONObject;

/**
 * Auto Gym sessions: stay inside an area around where the session started, battle every enemy gym there
 * (eggs are fine, raid bosses are not), place a defender once a gym falls, and fill gyms with a free
 * slot. The native controller finds gyms and presses the game's own screens; this class owns the session,
 * its settings and the movement. While a session runs, Battle until defeated, the gym auto attacks and
 * Gym automation's defender placement are on for the game, whatever their own switches say.
 */
public final class AutoGym {
    private AutoGym() {}
    /** Gym auto quick and charged attack and auto dodge (battle option bits 2, 3 and 8). */
    public static final int BATTLE_OPTIONS = 4 | 8 | 256;
    private static final Object LOCK=new Object();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static AutoGymPreferences preferences=new AutoGymPreferences(), session;
    private static long token=System.currentTimeMillis(), lastEvent, route, travelSerial, motionGeneration;
    private static boolean running,stopping,cleanupFailed,endedInError,battlePhase,traveling;
    private static String message="Not running";
    private static int defeated,deployed,completedRounds,activityCompletedRounds=-1;
    private static long nextGoalCheck;
    private static final DefenderGoal goal = new DefenderGoal();
    private static int initialDefenders;
    private static String selectedGym="";
    private static boolean maintenanceVisit, maintenanceInterrupted;
    private static volatile long todayLease;
    static void requestToday() { todayLease = SystemClock.elapsedRealtime() + 10_000L; }
    static boolean todayRequested() { return SystemClock.elapsedRealtime() < todayLease; }
    private static String day() {
        double lat = Control.currentLatitude(), lon = Control.currentLongitude();
        if (!CooldownState.valid(lat, lon)) return "";
        String zone = LocalTimeClock.known(TimeZoneLookup.zoneId(lat, lon));
        if (zone == null) return "";
        java.text.SimpleDateFormat date = new java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US);
        date.setTimeZone(java.util.TimeZone.getTimeZone(zone));
        return AccountProfiles.currentId() + "|" + date.format(new java.util.Date());
    }
    static DefenderGoal.Display defenderDisplay() {
        return goal.display(day(), SystemClock.elapsedRealtime());
    }
    static String goalBlock(AutoGymPreferences settings) {
        if (!settings.checksToday()) return null;
        String key = day();
        long now = SystemClock.elapsedRealtime();
        if (settings.skipAtCoinCap && goal.coinGoalReached(key, now)) return "50 PokéCoins earned or projected today";
        if (settings.maintainFiveDefenders && goal.deploymentCount(key, now) >= 5) return "Five defenders already deployed";
        return null;
    }
    static boolean goalReady(AutoGymPreferences settings) {
        if (!settings.checksToday()) return true;
        String key = day();
        long now = SystemClock.elapsedRealtime();
        return (!settings.maintainFiveDefenders || goal.deploymentCount(key, now) >= 0)
            && (!settings.skipAtCoinCap || goal.coinAllowsGym(key, now));
    }
    private static void observeToday(JSONObject event) {
        String key = day();
        if (key.isEmpty()) return;
        long now = SystemClock.elapsedRealtime();
        int coins = event.optInt("coins", -1);
        synchronized (goal) {
            if (event.optInt("bagRead") == 1)
                goal.observe(key, event.optString("ids"), coins, event.optString("timers"), now,
                    event.optInt("direct") == 1, event.optString("roster"));
            else goal.observeCoins(key, coins);
            if (event.optInt("gymsRead") == 1 || !event.optString("todayTimers").isEmpty())
                goal.displayTimers(key, event.optString("todayTimers"), event.optString("todaySpecies"), now);
        }
    }
    static int completedRounds() { synchronized (LOCK) { return running || stopping ? completedRounds : -1; } }

    static String battleProgress() { synchronized (LOCK) {
        return session == null || (!running && !stopping) ? "" :
            BattleFeed.gymProgress(defeated, session.maxGyms, deployed, session.deploy);
    }}
    public static AutoGymPreferences preferences(){synchronized(LOCK){return preferences.copy();}}
    public static void configure(AutoGymPreferences value){
        AutoGymPreferences copy=value.copy();copy.validate();
        synchronized(LOCK){if(running||stopping)throw new IllegalStateException("Stop Auto Gym before changing its settings.");preferences=copy;}
        Control.saveSettings();
    }
    public static void read(Properties p){goal.clear();synchronized(LOCK){preferences=new AutoGymPreferences();preferences.read(p);running=stopping=cleanupFailed=endedInError=traveling=false;session=null;token++;route=travelSerial=0;message="Not running";}}
    public static void write(Properties p){synchronized(LOCK){preferences.write(p);}}
    static int dashboardCount(){ synchronized(LOCK){return Math.max(defeated,deployed);} }
    public static boolean running(){synchronized(LOCK){return running||stopping;}}
    static boolean traveling(){synchronized(LOCK){return running&&session!=null&&session.walk&&traveling&&route!=0&&Control.engine.activeRouteToken()==route;}}
    static boolean cleanupFailed(){synchronized(LOCK){return cleanupFailed;}}
    static boolean endedInError(){synchronized(LOCK){return endedInError;}}
    /** Placing defenders for the session; Gym automation's own switches still apply otherwise. */
    public static boolean deploys(){synchronized(LOCK){return (running||stopping)&&session!=null&&session.deploy;}}
    public static boolean feeds(){synchronized(LOCK){return running&&session!=null&&session.feed;}}
    /** VGP+ stays off for a teleporting session; a walking one may catch and spin between gyms. */
    public static boolean pausesVgp(){synchronized(LOCK){return (running||stopping)&&(session==null||!session.walk);}}
    public static String status(){synchronized(LOCK){
        if(session==null)return message;
        boolean hasActivityTotal=activityCompletedRounds>=0;
        int count=hasActivityTotal?activityCompletedRounds:completedRounds;
        String rounds=running&&(battlePhase||activityCompletedRounds>0)
            ? " · "+count+(count==1?" round completed":" rounds completed")
                +(hasActivityTotal?" this activity":" at this gym")
            : "";
        return message+rounds+" · "+defeated+(session.maxGyms>0?"/"+session.maxGyms:"")+" won"+(session.deploy?" · "+deployed+" placed":"");
    }}
    public static void start(AutoGymPreferences value){start(value,true);}
    static void validateStart(AutoGymPreferences value){
        if(!Control.desiredEnabled())throw new IllegalStateException(Control.NEEDS_SPOOFING);
        if(!Control.automationReady())throw new IllegalStateException("Wait for the game and location to be ready.");
        if(MultiAccount.blocks(MultiAccount.Kind.GYM)||EzDailies.running()||AutoRaid.running()||AutoRocket.running()||AutoMax.running()||StampRally.running()||OneShotAutomation.enabled()||GiftBatchSettings.running()||Friends.running()||Trade.running()||BatchEvolutionSettings.enabled()||ShundoSniper.active())
            throw new IllegalStateException("Stop the current automation before starting Auto Gym.");
        if(Control.engine.walking||Control.gameRoutesRunning()||Control.automationPlanning())throw new IllegalStateException("Stop the current walk or Route first.");
        value.validate();
    }
    /** save=false: a multi-account run uses its own settings without writing them into this account's. */
    static void start(AutoGymPreferences value,boolean save){ start(value, save, false); }
    static void startWithoutToday(AutoGymPreferences value){ start(value, false, false, "", true); }

    static void startMaintenance(AutoGymPreferences settings) {
        synchronized (LOCK) { maintenanceInterrupted = false; }
        start(settings, false, true);
    }

    static boolean maintenanceInterrupted() { synchronized (LOCK) { return maintenanceInterrupted; } }

    private static void start(AutoGymPreferences value,boolean save,boolean maintenance){
        start(value,save,maintenance,"");
    }
    static void startSelected(String id){
        if(id==null||id.isEmpty()||id.length()>256||id.contains("|"))throw new IllegalArgumentException("Gym ID unavailable");
        if(AutomationManager.active())throw new IllegalStateException("Stop Automation Manager first.");
        AutoGymPreferences settings=preferences();
        settings.maxGyms=1;
        start(settings,false,false,id);
    }
    private static void start(AutoGymPreferences value,boolean save,boolean maintenance,String id){
        start(value,save,maintenance,id,false);
    }
    private static void start(AutoGymPreferences value,boolean save,boolean maintenance,String id,boolean allowMissingToday){
        AutoGymPreferences copy=value.copy();validateStart(copy);
        String block = goalBlock(copy);
        if (block != null) throw new IllegalStateException(block);
        if (!goalReady(copy)) {
            requestToday();
            if (!allowMissingToday)
                throw new IllegalStateException("Waiting for Today gym data. Try Start again after it refreshes.");
        }
        if (copy.maintainFiveDefenders) copy.deploy = true;
        int count = copy.maintainFiveDefenders ? Math.max(0, defenderDisplay().count) : 0;
        if(save)configure(copy);
        synchronized(LOCK){if(running||stopping)throw new IllegalStateException("Already running.");selectedGym=id;session=copy.copy();token++;defeated=deployed=completedRounds=0;activityCompletedRounds=-1;nextGoalCheck=0;initialDefenders=count;maintenanceVisit=maintenance;travelSerial=route=0;motionGeneration=Control.engine.routeGeneration();lastEvent=SystemClock.elapsedRealtime();running=true;stopping=cleanupFailed=endedInError=battlePhase=traveling=false;message="Looking for gyms";}
        Control.event("auto-gym-session","Started; within "+AutoGymPreferences.radiusSummary(value.radiusM)+(value.walk?"; walking":"; teleporting")
            +(value.deploy?"; placing defenders":"")+(value.maxGyms>0?"; up to "+value.maxGyms+" gyms":""));
    }
    public static void stop(){synchronized(LOCK){if(!running&&!stopping)return;running=false;stopping=true;traveling=false;message="Stopping after the current gym";stopMovement();}}
    private static void stopMovement(){traveling=false;if(route!=0){Control.engine.stopRoute(route);route=0;}}
    public static void reset(){goal.clear();synchronized(LOCK){stopMovement();running=stopping=cleanupFailed=endedInError=traveling=false;token++;session=null;travelSerial=0;message="Not running";}}
    /** Called by the main movement loop. Manual movement ends the session's travel. */
    public static void tick(boolean manual){
        AutoGymPreferences current;
        long now = SystemClock.elapsedRealtime();
        synchronized (LOCK) {
            current = running ? session : null;
            if (now >= nextGoalCheck) nextGoalCheck = now + 1000;
            else current = null;
        }
        String block = current == null || !current.checksToday() ? null : goalBlock(current);
        synchronized(LOCK){
        if(!running&&!stopping)return;
        if (running && session != null && ((current == session && block != null)
                || (session.maintainFiveDefenders && initialDefenders + deployed >= 5)
                || (maintenanceVisit && deployed > 0))) {
            stop();
            message = block != null ? block : maintenanceVisit ? "Defender placed" : "Five defenders deployed";
        }
        if(running&&(manual||Control.engine.routeGeneration()!=motionGeneration)){
            if (maintenanceVisit) maintenanceInterrupted = true;
            stopMovement();running=false;stopping=true;message="Stopping: movement changed";
        }
        if(now-lastEvent>45000){
            stopMovement();
            running=stopping=false;
            cleanupFailed=true;
            endedInError=true;
            token++;
            message="Stopped: Auto Gym stopped responding; check the game before restarting.";
        }
    }}
    /** The slot-12 command while a session runs, else null. */
    public static String config(){
        if(!running())return null;
        // Cooldown consults location/state; never acquire its lock while holding LOCK.
        long cooldown=Math.max(0,Math.min(7200000L,Cooldown.remaining()));
        synchronized(LOCK){
            if((!running&&!stopping)||session==null)return null;
            AutoGymPreferences p=session;
            return (selectedGym.isEmpty()?"A1|":"A2|"+selectedGym+"|")+token+"|"+(running?1:0)+"|"+(p.walk?1:0)+"|"+p.radiusM+"|"+cooldown+"|"+p.maxGyms+"|"+(p.deploy?1:0);
        }
    }
    public static void publish(String detail){
        String observedTeam="";
        try{
            JSONObject event=new JSONObject(detail);
            if ("today-goal".equals(event.optString("phase"))) { observeToday(event); return; }
            long received=event.getLong("token");
            synchronized(LOCK){
                if(received!=token||(!running&&!stopping))return;
                String phase=event.optString("phase","");
                if(phase.isEmpty())throw new IllegalArgumentException("Missing phase");
                lastEvent=SystemClock.elapsedRealtime();
                if(event.has("detail"))return;  // diagnostics only go to the log
                long serial=0;double lat=0,lon=0;
                if("travel".equals(phase)){
                    serial=event.getLong("travel");lat=event.getDouble("latitude");lon=event.getDouble("longitude");
                    if(serial<=0||!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)
                        throw new IllegalArgumentException("Invalid travel");
                }
                message=event.optString("message",message);
                defeated=Math.max(defeated,event.optInt("defeated",defeated));
                deployed=Math.max(deployed,event.optInt("deployed",deployed));
                completedRounds=event.optInt("completedRounds",completedRounds);
                activityCompletedRounds=event.optInt("activityCompletedRounds",activityCompletedRounds);
                battlePhase="battle".equals(phase);
                if("done".equals(phase)||"stopped".equals(phase)||"error".equals(phase)){
                    observedTeam=event.optString("team","");
                    stopMovement();
                    cleanupFailed=event.optBoolean("cleanupFailed");
                    endedInError="error".equals(phase);
                    running=stopping=false;
                } else {
                    // Never keep walking once a gym is opened, whatever the travel state.
                    if("opening".equals(phase)||battlePhase||"leaving".equals(phase)||"deploying".equals(phase)){
                        traveling=false;
                        // Our own stop changes the route generation; record it so tick() doesn't read it as manual movement.
                        if(route!=0){stopMovement();motionGeneration=Control.engine.routeGeneration();}
                    } else if(!"travel".equals(phase)){
                        traveling=false;
                    }
                    if("travel".equals(phase)&&running){
                        if(serial<=travelSerial)return;travelSerial=serial;
                        final long sequence=serial;final double latitude=lat,longitude=lon;
                        MAIN.post(()->Control.autoGymTravel(received,sequence,latitude,longitude));
                    }
                }
            }
            if(!observedTeam.isEmpty())TrainerTeam.cacheObserved(AccountProfiles.currentId(),observedTeam);
        }catch(Exception invalid){Control.event("auto-gym-diagnostic","Invalid controller event: "+invalid.getClass().getSimpleName()+": "+invalid.getMessage());}
    }
    // Control holds its state lock first, matching preference reload/export lock order.
    static void travel(long received,long serial,double lat,double lon){synchronized(LOCK){
        if(received!=token||!running||serial!=travelSerial)return;
        if(!Control.automationReady()){stop();message="Stopping: game unavailable before travel";return;}
        try{
            if(session.walk){Control.walkRoute(new double[][]{{lat,lon}});route=Control.engine.activeRouteToken();traveling=route!=0;}
            else {Control.teleport(lat,lon);route=0;traveling=false;}
            motionGeneration=Control.engine.routeGeneration();
        }catch(IllegalArgumentException unavailable){stop();message="Stopping: "+unavailable.getMessage();}
    }}
}
