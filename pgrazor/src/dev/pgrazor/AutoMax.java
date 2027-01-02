package dev.pgrazor;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Properties;
import org.json.JSONObject;

/**
 * Auto Max sessions: walk (or teleport) to Power Spots with a Max Battle of the chosen tiers, join the
 * game's lobby, battle, optionally add a Pokémon to the Power Spot after a win, catch the boss and move
 * on. The native controller finds Power Spots and presses the game's own screens; this class owns the
 * session, its settings and the movement. While a session runs the Dynamax auto attacks, Auto throw and
 * Quick Catch's summary step are on for the game, whatever their own switches say, and back to those
 * switches when it ends.
 */
public final class AutoMax {
    private AutoMax() {}
    /** Dynamax auto quick, charged and Max attack (battle option bits 4, 5 and 6). */
    public static final int BATTLE_OPTIONS = 16 | 32 | 64;
    private static final Object LOCK=new Object();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static AutoMaxPreferences preferences=new AutoMaxPreferences(), session;
    private static long token=System.currentTimeMillis(), lastEvent, route, travelSerial, motionGeneration;
    private static boolean running,stopping,controllerTimedOut;
    private static String lastPhase="";
    private static int mpTotal = -1, mpCapacity = -1, mpToday = -1, mpLimit = -1;
    private static String message="Not running";
    private static int completed;
    private static boolean stoppedOnLowParticles;
    public static AutoMaxPreferences preferences(){synchronized(LOCK){return preferences.copy();}}
    public static void configure(AutoMaxPreferences value){
        AutoMaxPreferences copy=value.copy();copy.validate();
        synchronized(LOCK){if(running||stopping)throw new IllegalStateException("Stop Auto Max before changing its settings.");preferences=copy;}
        Control.saveSettings();
    }
    public static void read(Properties p){synchronized(LOCK){preferences=new AutoMaxPreferences();preferences.read(p);running=stopping=false;session=null;token++;route=travelSerial=0;message="Not running";}}
    public static void write(Properties p){synchronized(LOCK){preferences.write(p);}}
    public static boolean running(){synchronized(LOCK){return running||stopping;}}
    static boolean rotationNeedsReview(){synchronized(LOCK){return session!=null&&controllerTimedOut;}}
    static boolean managedNeedsReview(){synchronized(LOCK){return session!=null&&(controllerTimedOut||"error".equals(lastPhase));}}
    /** VGP+ stays off for a teleporting session or when specific bosses are selected; a walking unrestricted session lets it run between Power Spots. */
    public static boolean pausesVgp(){synchronized(LOCK){return (running||stopping)&&(session==null||!session.walk||!session.bosses.isEmpty());}}
    static boolean isScanningNoTarget(){synchronized(LOCK){return running&&("scanning".equals(lastPhase)||"waiting".equals(lastPhase));}}
    static int berryOverride(){
        int mode;
        synchronized(LOCK){if((!running&&!stopping)||session==null)return 0;mode=session.berryMode;}
        if(mode==AutoRocketPreferences.BERRY_SILVER_PINAP){
            if(Control.berryCount(AutoRocketPreferences.BERRY_SILVER_PINAP)>0)return AutoRocketPreferences.BERRY_SILVER_PINAP;
            if(Control.berryCount(AutoRocketPreferences.BERRY_PINAP)>0)return AutoRocketPreferences.BERRY_PINAP;
            return 0;
        }
        if(mode==AutoRocketPreferences.BERRY_GOLDEN_RAZZ){
            if(Control.berryCount(AutoRocketPreferences.BERRY_GOLDEN_RAZZ)>0)return AutoRocketPreferences.BERRY_GOLDEN_RAZZ;
            if(Control.berryCount(AutoRocketPreferences.BERRY_RAZZ)>0)return AutoRocketPreferences.BERRY_RAZZ;
            return 0;
        }
        return mode>0&&Control.berryCount(mode)>0?mode:0;
    }
    static void observeMpTotals(String detail){
        if(detail==null||!detail.startsWith("{"))return;
        try{
            JSONObject obj=new JSONObject(detail);
            int total=obj.optInt("total",-1),cap=obj.optInt("capacity",-1),today=obj.optInt("today",-1),lim=obj.optInt("limit",-1);
            synchronized(LOCK){
                if(total>=0)mpTotal=total;
                if(cap>=0)mpCapacity=cap;
                if(today>=0)mpToday=today;
                if(lim>=0)mpLimit=lim;
            }
        }catch(Exception ignored){}
    }
    static String mpSummary(){
        synchronized(LOCK){
            if(mpTotal<0||mpCapacity<0)return "Max Particles: waiting for map data";
            String base="Max Particles: "+mpTotal+"/"+mpCapacity;
            if(mpToday>=0&&mpLimit>=0)base+=" · today "+mpToday+"/"+mpLimit;
            return base;
        }
    }
    public static String status(){synchronized(LOCK){return message+(session==null?"":" · "+completed+"/"+session.maxBattles+" battles");}}
    static int completedCount(){synchronized(LOCK){return session==null?0:completed;}}
    static boolean managedCompleted(){synchronized(LOCK){
        return session!=null&&"done".equals(lastPhase)&&completed>0;
    }}
    static boolean managedLowParticles(){synchronized(LOCK){
        return session!=null&&session.stopWhenOutOfMp&&"stopped".equals(lastPhase)&&stoppedOnLowParticles;
    }}
    public static void start(AutoMaxPreferences value){start(value,true);}
    /** save=false: a multi-account run uses its own settings without writing them into this account's. */
    static void start(AutoMaxPreferences value,boolean save){
        if(!Control.desiredEnabled())throw new IllegalStateException(Control.NEEDS_SPOOFING);
        if(!Control.automationReady())throw new IllegalStateException("Wait for the game and location to be ready.");
        if(MultiAccount.blocks(MultiAccount.Kind.MAX)||EzDailies.running()||AutoRaid.running()||AutoRocket.running()||AutoGym.running()||StampRally.running()||OneShotAutomation.enabled()||GiftBatchSettings.running()||Friends.running()||Trade.running()||BatchEvolutionSettings.enabled()||ShundoSniper.active()||GymAutomationSettings.running())
            throw new IllegalStateException("Stop the current automation before starting Auto Max.");
        if(Control.engine.walking||Control.gameRoutesRunning()||Control.automationPlanning())throw new IllegalStateException("Stop the current walk or Route first.");
        AutoMaxPreferences copy=value.copy();copy.validate();
        if(copy.skipOutsideBattleHours&&AutoMaxPreferences.isOutsideBattleHoursNow())
            throw new IllegalStateException("Max Battles are unavailable between 9 PM and 6 AM local time.");
        if(save)configure(copy);
        synchronized(LOCK){if(running||stopping)throw new IllegalStateException("Already running.");session=copy.copy();token++;completed=0;travelSerial=route=0;lastPhase="";motionGeneration=Control.engine.routeGeneration();lastEvent=SystemClock.elapsedRealtime();running=true;stopping=controllerTimedOut=stoppedOnLowParticles=false;message="Looking for Max Battles";}
        Control.event("auto-max-session","Started; "+AutoMaxPreferences.tierSummary(value.tierMask)+"; bosses "+(value.bosses.isEmpty()?"any":value.bosses)
            +"; min trainers "+value.minPlayers+(value.station?"; stationing":"")+(value.collect?"; collecting Max Particles":""));
    }
    public static void stop(){synchronized(LOCK){if(!running&&!stopping)return;running=false;stopping=true;message="Stopping after the current battle";stopMovement();}}
    private static void stopMovement(){if(route!=0){Control.engine.stopRoute(route);route=0;}}
    public static void reset(){synchronized(LOCK){stopMovement();running=stopping=false;token++;session=null;travelSerial=0;lastPhase="";message="Not running";}}
    /** Called by the main movement loop. Manual movement ends the session's travel. */
    public static void tick(boolean manual){synchronized(LOCK){
        if(!running&&!stopping)return;
        if(running&&(manual||Control.engine.routeGeneration()!=motionGeneration)){stopMovement();running=false;stopping=true;message="Stopping: movement changed";}
        if(SystemClock.elapsedRealtime()-lastEvent>45000){stopMovement();running=stopping=false;controllerTimedOut=true;token++;message="Stopped: Auto Max stopped responding; check the game before restarting.";}
    }}
    /** The slot-12 command while a session runs, else null. */
    public static String config(){
        if(!running())return null;
        // Cooldown consults location/state; never acquire its lock while holding LOCK.
        long cooldown=Math.max(0,Math.min(7200000L,Cooldown.remaining()));
        synchronized(LOCK){
            if((!running&&!stopping)||session==null)return null;
            AutoMaxPreferences p=session;
            return "X3|"+token+"|"+(running?1:0)+"|"+p.tierMask+"|"+p.maxBattles+"|"+p.minPlayers+"|"+(p.walk?1:0)+"|"+(p.station?1:0)+"|"+(p.collect?1:0)+"|"+cooldown+"|"+p.maxDistanceKm*1000+"|"+p.bosses+"|"+p.waitSeconds+"|"+p.bossLimits;
        }
    }
    public static void publish(String detail){
        try{
            JSONObject event=new JSONObject(detail);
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
                lastPhase=phase;
                message=event.optString("message",message);
                if(running&&session!=null&&session.stopWhenOutOfMp&&message!=null&&message.toLowerCase(java.util.Locale.ROOT).contains("not enough max particles")){
                    stoppedOnLowParticles=true;running=false;stopping=true;stopMovement();
                }
                completed=Math.min(session.maxBattles,Math.max(completed,event.optInt("completed",completed)));
                if("done".equals(phase)||"stopped".equals(phase)||"error".equals(phase)){stopMovement();running=stopping=false;return;}
                // Never keep walking once a Power Spot is opened, whatever the travel state.
                if("opening".equals(phase)||"joining".equals(phase)||"lobby".equals(phase)||"battle".equals(phase)||"catching".equals(phase)){
                    // Our own stop changes the route generation; record it so tick() doesn't read it as manual movement.
                    if(route!=0){stopMovement();motionGeneration=Control.engine.routeGeneration();}
                }
                if("travel".equals(phase)&&running){
                    if(serial<=travelSerial)return;travelSerial=serial;
                    final long sequence=serial;final double latitude=lat,longitude=lon;
                    MAIN.post(()->Control.autoMaxTravel(received,sequence,latitude,longitude));
                }
            }
        }catch(Exception invalid){Control.event("auto-max-diagnostic","Invalid controller event: "+invalid.getClass().getSimpleName()+": "+invalid.getMessage());}
    }
    // Control holds its state lock first, matching preference reload/export lock order.
    static void travel(long received,long serial,double lat,double lon){synchronized(LOCK){
        if(received!=token||!running||serial!=travelSerial)return;
        if(!Control.automationReady()){stop();message="Stopping: game unavailable before travel";return;}
        try{
            if(session.walk){Control.walkRoute(new double[][]{{lat,lon}});route=Control.engine.activeRouteToken();}
            else {Control.teleport(lat,lon);route=0;}
            motionGeneration=Control.engine.routeGeneration();
        }catch(IllegalArgumentException unavailable){stop();message="Stopping: "+unavailable.getMessage();}
    }}
}
