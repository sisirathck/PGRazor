package dev.pgrazor;

import android.os.Handler;
import android.os.Looper;
import android.os.SystemClock;
import java.util.Properties;
import org.json.JSONObject;

/** Explicit raid sessions. A restart/account change never resumes spending passes. */
public final class AutoRaid {
    private AutoRaid() {}
    /** Raid auto quick attack (battle option bit 0). Enabled temporarily while Auto-Raid runs. */
    public static final int BATTLE_OPTIONS = 1;
    static final String WAIT_FOR_GAME = "Wait for the game and location to be ready.";
    private static final Object LOCK=new Object();
    private static final Handler MAIN=new Handler(Looper.getMainLooper());
    private static AutoRaidPreferences preferences=new AutoRaidPreferences(), session;
    private static long token=System.currentTimeMillis(), lastEvent, route, travelSerial, abandonedSerial, motionGeneration;
    private static boolean running,stopping;
    private static boolean managedSession,returnPending;
    private static boolean endVisitOnJoinRefusal;
    private static long returnRoute;
    private static boolean hasStart;
    private static double startLat, startLon;
    private static String lastPhase="";
    // Native completion and explicit user review are separate. A missing outcome remains unconfirmed.
    private static boolean rotationSafe;
    private static boolean manuallyReviewed;
    static boolean rotationSafe(){synchronized(LOCK){return session!=null&&!running&&!stopping&&rotationSafe;}}
    static boolean joinRefusedForRotation(){synchronized(LOCK){
        return rotationSafe() && endVisitOnJoinRefusal && "join-refused".equals(lastPhase);
    }}
    static boolean rotationNeedsReview(){synchronized(LOCK){return session!=null&&!running&&!stopping&&!rotationSafe&&!manuallyReviewed;}}
    static long reviewToken(){synchronized(LOCK){return token;}}
    static boolean acknowledgeReview(long expected){synchronized(LOCK){
        if(token!=expected||running||stopping)return false;
        manuallyReviewed=true;
        return true;
    }}
    static boolean isScanningNoTarget(){synchronized(LOCK){return running&&"scanning".equals(lastPhase);}}
    private static String message="Not running";
    private static int completed;
    public static AutoRaidPreferences preferences(){synchronized(LOCK){return preferences.copy();}}
    public static void configure(AutoRaidPreferences value){
        AutoRaidPreferences copy=value.copy();copy.validate();
        synchronized(LOCK){if(running||stopping)throw new IllegalStateException("Stop Auto-Raid before changing its settings.");preferences=copy;}
        Control.saveSettings();
    }
    public static void read(Properties p){synchronized(LOCK){preferences=new AutoRaidPreferences();preferences.read(p);running=stopping=false;session=null;token++;route=travelSerial=0;message="Not running";}}
    public static void write(Properties p){synchronized(LOCK){preferences.write(p);}}
    public static boolean running(){synchronized(LOCK){return running||stopping;}}
    public static String status(){synchronized(LOCK){return message+(session==null?"":" · "+completed+"/"+session.maxRaids+" raids");}}
    static int completedCount(){synchronized(LOCK){return session==null?0:completed;}}
    static boolean managedCompleted(){synchronized(LOCK){return rotationSafe()&&"done".equals(lastPhase)&&completed>0;}}
    static boolean managedOutOfPasses(){synchronized(LOCK){
        return rotationSafe()&&"stopped".equals(lastPhase)&&message.startsWith("Out of allowed raid passes");
    }}
    public static void start(AutoRaidPreferences value){start(value,true);}
    static void validateStart(AutoRaidPreferences value){
        if(!Control.desiredEnabled())throw new IllegalStateException(Control.NEEDS_SPOOFING);
        if(!Control.automationReady())throw new IllegalStateException(WAIT_FOR_GAME);
        if(MultiAccount.blocks(MultiAccount.Kind.RAID)||EzDailies.running()||AutoRocket.running()||AutoMax.running()||AutoGym.running()||StampRally.running()||OneShotAutomation.enabled()||GiftBatchSettings.running()||Friends.running()||Trade.running()||BatchEvolutionSettings.enabled()||ShundoSniper.active()||GymAutomationSettings.running())
            throw new IllegalStateException("Stop the current automation before starting Auto-Raid.");
        if(Control.gameRoutesRunning())throw new IllegalStateException("Stop the active in-game Route before starting Auto-Raid.");
        synchronized(LOCK){
            if(Control.engine.walking&&(returnRoute==0||returnRoute!=Control.engine.activeRouteToken()))
                throw new IllegalStateException("Stop the active walk before starting Auto-Raid.");
        }
        value.validate();
    }
    /** save=false: a multi-account or Automation Manager run uses its own settings without writing them into this account's. */
    static void start(AutoRaidPreferences value,boolean save){
        start(value,save,false,false);
    }
    static void startManaged(AutoRaidPreferences value,boolean rotating){start(value,false,true,rotating);}
    private static void start(AutoRaidPreferences value,boolean save,boolean managed,boolean rotating){
        AutoRaidPreferences copy=value.copy();validateStart(copy);
        if(save)configure(copy);
        synchronized(LOCK){
            if(running||stopping)throw new IllegalStateException("Already running.");
            cancelReturn();
            managedSession=managed;
            endVisitOnJoinRefusal=rotating;
            session=copy.copy();token++;completed=0;travelSerial=abandonedSerial=route=0;
            startLat=Control.engine.latitude;startLon=Control.engine.longitude;
            hasStart=Double.isFinite(startLat)&&Double.isFinite(startLon)&&Math.abs(startLat)<=90&&Math.abs(startLon)<=180;
            lastPhase="";
            motionGeneration=Control.engine.routeGeneration();lastEvent=SystemClock.elapsedRealtime();running=true;stopping=false;rotationSafe=manuallyReviewed=false;message="Checking raid support";
        }
        Control.event("auto-raid-session","Started; Premium passes "+(value.premiumPass?"allowed":"disabled"));
    }
    public static void stop(){synchronized(LOCK){cancelReturn();if(!running&&!stopping)return;running=false;stopping=true;message="Stopping; waiting for the current raid action";stopMovement();}}
    private static void stopMovement(){if(route!=0){Control.engine.stopRoute(route);route=0;}}
    private static void cancelReturn(){returnPending=false;Control.engine.stopRoute(returnRoute);returnRoute=0;}
    static void cancelManagedReturn(){synchronized(LOCK){if(managedSession)cancelReturn();}}
    public static void reset(){synchronized(LOCK){cancelReturn();stopMovement();running=stopping=managedSession=false;token++;session=null;travelSerial=abandonedSerial=0;hasStart=false;lastPhase="";message="Not running";}}
    static void suspend(){synchronized(LOCK){
        cancelReturn();
        if(!running&&!stopping)return;
        stopMovement();running=stopping=false;token++;
        message="Stopped: the raid was interrupted; check the game before restarting.";
    }}
    /** Called by the main movement loop. Manual movement revokes this session's travel. */
    public static void tick(boolean manual){synchronized(LOCK){
        if(!running&&!stopping)return;
        if(running&&(manual||Control.engine.routeGeneration()!=motionGeneration)){stopMovement();running=false;stopping=true;message="Stopping: movement changed";}
        if(SystemClock.elapsedRealtime()-lastEvent>45000){stopMovement();running=stopping=false;token++;message="Stopped: raid controller stopped responding; check the game before restarting.";}
    }}
    public static String config(){
        if(!running())return null;
        // Cooldown consults location/state; never acquire its lock while holding LOCK.
        long cooldown=Math.max(0,Math.min(7200000L,Cooldown.remaining()));
        synchronized(LOCK){
        if((!running&&!stopping)||session==null)return null;
        AutoRaidPreferences p=session;
            return (endVisitOnJoinRefusal?"R5|":"R4|")+token+"|"+(running?1:0)+"|"+p.tierMask+"|"+p.maxRaids+"|"+p.minPlayers+"|"+p.waitSeconds+"|"+(p.walk?1:0)+"|"+(p.freePass?1:0)+"|"+(p.premiumPass?1:0)+"|"+(p.stopOnShiny?1:0)+"|"+p.bosses+"|"+cooldown+"|"+p.berryMode()+"|"+p.maxDistanceKm*1000+"|"+p.bossLimits+(endVisitOnJoinRefusal?"|1":"");
    }}
    public static void publish(String detail){
        try{
            JSONObject event=new JSONObject(detail);
            long received=event.getLong("token");
            synchronized(LOCK){
                if(received!=token||(!running&&!stopping))return;
                String phase=event.optString("phase","");
                if(phase.isEmpty())throw new IllegalArgumentException("Missing raid phase");
                MultiAccount.recordRaidEvent(event);
                long serial=0;double lat=0,lon=0;
                if("travel".equals(phase)){
                    serial=event.getLong("travel");lat=event.getDouble("latitude");lon=event.getDouble("longitude");
                    if(serial<=0||!Double.isFinite(lat)||!Double.isFinite(lon)||Math.abs(lat)>90||Math.abs(lon)>180)
                        throw new IllegalArgumentException("Invalid raid travel");
                }
                lastEvent=SystemClock.elapsedRealtime();
                lastPhase=phase;
                message=event.optString("message",message);completed=Math.min(session.maxRaids,Math.max(completed,event.optInt("completed",completed)));
                boolean joinRefused="join-refused".equals(phase);
                if("done".equals(phase)||"stopped".equals(phase)||"error".equals(phase)||joinRefused){
                    String outcome=event.optString("outcome","");
                    rotationSafe="none".equals(outcome)||"lost".equals(outcome)||"caught".equals(outcome)||"fled".equals(outcome);
                    returnPending=!joinRefused&&!stopping&&rotationSafe&&!"error".equals(phase)&&session.returnToStart&&hasStart;
                    double retLat=startLat,retLon=startLon;boolean retWalk=session.walk;
                    stopMovement();running=stopping=false;
                    if(returnPending)MAIN.post(()->Control.autoRaidReturn(received,retLat,retLon,retWalk));
                    return;
                }
                // The raid was given up: stop walking to it, or the walk goes on while the next one is chosen.
                if("leaving".equals(phase)){
                    abandonedSerial=travelSerial;
                    // Our own stop changes the route generation; record it so tick() doesn't read it as manual movement.
                    if(route!=0){stopMovement();motionGeneration=Control.engine.routeGeneration();}
                }
                if("travel".equals(phase)&&running){
                    if(serial<=travelSerial)return;travelSerial=serial;
                    final long sequence=serial;final double latitude=lat,longitude=lon;
                    MAIN.post(()->Control.autoRaidTravel(received,sequence,latitude,longitude));
                }
            }
        }catch(Exception invalid){Control.event("auto-raid-diagnostic","Invalid raid controller event: "+invalid.getClass().getSimpleName()+": "+invalid.getMessage());}
    }
    // Control holds its state lock first, matching preference reload/export lock order.
    static void travel(long received,long serial,double lat,double lon){synchronized(LOCK){
        if(received!=token||!running||serial!=travelSerial||serial==abandonedSerial)return;
        if(!Control.automationReady()){stop();message="Stopping: game unavailable before travel";return;}
        try{
            if(session.walk){Control.walkRoute(new double[][]{{lat,lon}});route=Control.engine.activeRouteToken();}
            else {Control.teleport(lat,lon);route=0;}
            motionGeneration=Control.engine.routeGeneration();
        }catch(IllegalArgumentException unavailable){stop();message="Stopping: "+unavailable.getMessage();}
    }}
    static void returnToStart(long received,double lat,double lon,boolean walk){synchronized(LOCK){
        if(received!=token||running||stopping||!returnPending)return;
        returnPending=false;
        if(!Control.automationReady())return;
        try{
            if(walk){Control.walkRoute(new double[][]{{lat,lon}});returnRoute=Control.engine.activeRouteToken();}
            else Control.teleport(lat,lon);
            Control.event("auto-raid-return","Returning to session start point");
        }catch(IllegalArgumentException ignored){}
    }}
}
