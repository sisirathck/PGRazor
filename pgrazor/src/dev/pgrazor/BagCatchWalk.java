package dev.pgrazor;

import android.os.SystemClock;

/** Walks to loaded Pokémon while the inventory controller holds spinning for ball reserves. */
final class BagCatchWalk {
    private static volatile int phase;
    private static volatile long seen;
    private static long owned, nextAttempt;
    private static int routePhase;
    private static double[] lastStop;
    private BagCatchWalk(){}
    static void observe(String value){phase="1".equals(value)?1:"2".equals(value)?2:0;seen=SystemClock.elapsedRealtime();}
    static boolean needed(){
        long age=SystemClock.elapsedRealtime()-seen;
        return SmartCatchSettings.bagPriority()&&phase!=0&&age>=0&&age<12000;
    }
    static String status(){
        if(!needed())return "";
        return phase==1?"Catching until ball reserves are reached":"Catching Pokémon and refilling balls at PokéStops";
    }
    static void tick(boolean joystick){
        boolean run=needed()&&Control.foregroundActive()&&Control.vgpAllowed()&&!joystick;
        if(!run){
            if(owned!=0){Control.engine.stopRoute(owned);owned=0;}
            return;
        }
        if(owned!=0&&routePhase!=phase){Control.engine.stopRoute(owned);owned=0;}
        // Leave a user or another automation's route intact. Catching continues along it.
        if(Control.engine.walking||MapWalkDetour.canResume()||SpinCooldownCoordinator.busy()||Control.gameRoutesRunning())return;
        long now=SystemClock.elapsedRealtime();
        Control.nearby.touch();
        Control.nearby.observe(AccountProfiles.currentId(),Control.engine.latitude,Control.engine.longitude);
        if(now<nextAttempt)return;
        nextAttempt=now+1500;
        double lat=Control.engine.latitude,lon=Control.engine.longitude;
        double[] destination=null;
        double distance=Double.POSITIVE_INFINITY;
        if(phase==1)for(NearbyData.NativeRow row:Control.nearby.nativeRows()){
            double d=NearbyData.distanceMeters(lat,lon,row.lat,row.lon);
            if(d>=15&&d<distance){destination=new double[]{row.lat,row.lon};distance=d;}
        }
        if(destination==null){
            Control.leaseMapPoi();
            double[][] points=AutoWalkDialog.parse(Control.mapPoiSnapshot());
            if(points!=null)for(double[] point:points){
                double d=NearbyData.distanceMeters(lat,lon,point[0],point[1]);
                if(d<30||d>=distance||java.util.Arrays.equals(lastStop,point))continue;
                destination=point;
                distance=d;
            }
        }
        if(destination==null)return;
        try{
            Control.startAutoWalk(new double[][]{destination},false);
            lastStop=destination;
            owned=Control.engine.activeRouteToken();
            routePhase=phase;
        }catch(IllegalArgumentException ignored){}
    }
}
