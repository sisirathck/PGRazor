package dev.pgrazor;

import android.app.Activity;
import android.app.Application;
import android.os.Handler;
import android.os.SystemClock;
import java.io.File;

/** Run Control's actual activity callbacks against the test Pad. */
public final class ControlScreenResumeTest {
    static void check(boolean condition,String message){
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args){
        class App extends Application {
            ActivityLifecycleCallbacks callbacks;
            public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks c){callbacks=c;}
            public File getFilesDir(){return new File(args[0],"screen-resume");}
        }
        App app=new App();
        Control.begin(app);
        Application.ActivityLifecycleCallbacks lifecycle=app.callbacks;
        Activity game=new Activity(),other=new Activity();
        lifecycle.onActivityResumed(game);
        Pad initial=Pad.latest;
        Control.openSniper(other);
        check(initial.sniperOpens==0,"A different activity cannot open the game's Sniper window");
        Control.openSniper(game);
        check(initial.sniperOpens==1,"Sniper belongs to the foreground panel");
        Pad.Screen screen=new Pad.Screen();
        initial.screen=screen;
        lifecycle.onActivityPaused(game);
        lifecycle.onActivityStopped(game);
        lifecycle.onActivityResumed(other);
        check(Pad.latest.screen==null,"A second activity must not receive the game's screen");
        lifecycle.onActivityPaused(other);
        lifecycle.onActivityResumed(game);
        check(Pad.latest!=initial && Pad.latest.screen==screen,"Return to the same activity");
        Control.openSniper(game);
        check(Pad.latest.sniperOpens==1 && initial.sniperOpens==1,"Use the replacement panel after resume");
        Pad.latest.screen=null;
        lifecycle.onActivityPaused(game);
        lifecycle.onActivityResumed(game);
        check(Pad.latest.screen==null,"An explicitly closed screen stays closed");
        Pad.latest.screen=screen;
        lifecycle.onActivityPaused(game);
        lifecycle.onActivityDestroyed(game);
        lifecycle.onActivityResumed(game);
        check(Pad.latest.screen==null,"Destroy clears pending navigation");

        Control.connect();
        Handler.drain();
        Control.engine.position(0, 0);
        AutomationManagerPlan.Step walk = new AutomationManagerPlan.Step("walk", AutomationManagerPlan.Kind.WALK,
            0, 350, 3, -1, -1, 9, -1, -1, -1, 0).withTimeLimit(1);
        AutomationManager.replaceActivities(java.util.Collections.singletonList(walk));
        AutomationManager.setPresetEnabled(true, new double[][]{{0.001, 0}, {0.002, 0}});
        for (int i = 0; i < 150; i++) AutomationManager.recordSpin();
        check(AutomationManager.liveAction().contains("150/350 spun"), "Walk starts with 150 credited spins");
        long route = Control.engine.routeGeneration();
        double start = Control.engine.latitude;

        lifecycle.onActivityPaused(game);
        lifecycle.onActivityStopped(game);
        check(AutomationManager.active() && AutomationManager.pauseRequested(), "Minimizing pauses the plan");
        check(!Control.engine.enabled && Control.engine.routeGeneration() == route, "Background keeps the route without movement");
        check(AutomationManager.spinLaneHeld(), "Spin lane pauses in the background");
        SystemClock.now += 120_000;
        lifecycle.onActivityResumed(game);
        check(AutomationManager.pauseRequested() && !Control.engine.enabled, "Return with an expired lease leaves the walk paused");
        AutomationManager.togglePause();
        check(AutomationManager.pauseRequested(), "Resume waits for the location adapter");
        Control.renewLease();
        Handler.drain();
        Control.stepMotion(1, false);
        check(Control.engine.latitude == start, "Returning to the app does not move while paused");
        check(AutomationManager.liveAction().contains("150/350 spun"), "The app still shows 150 spins after minimizing");
        check(Control.engine.routeGeneration() == route, "Foreground restore keeps the original route");

        AutomationManager.togglePause();
        Control.stepMotion(1, false);
        AutomationManager.recordSpin();
        check(Control.engine.latitude != start, "Resume continues walking on the original route");
        check(AutomationManager.liveAction().contains("151/350 spun"), "The next spin continues the count");
        check(AutomationManager.liveAction().contains("Pass 1/3"), "The active route pass survives");
        AutomationManager.stop();
        check(!AutomationManager.active() && !Control.engine.walking, "Stop still ends the plan and route");

        // Transient pause/resume with a live lease auto-resumes the walk so paused=true cannot get stuck.
        Control.renewLease();
        Handler.drain();
        AutomationManager.setPresetEnabled(true, new double[][]{{0.001, 0}, {0.002, 0}});
        double beforeTransient = Control.engine.latitude;
        lifecycle.onActivityPaused(game);
        check(AutomationManager.pauseRequested(), "Brief pause sets paused state");
        lifecycle.onActivityResumed(game);
        check(!AutomationManager.pauseRequested() && Control.engine.enabled, "Return with a live lease auto-resumes managed walk");
        Control.stepMotion(1, false);
        check(Control.engine.latitude != beforeTransient, "Auto-resumed walk continues moving");

        // Manual pause must stay paused across background/foreground transitions.
        AutomationManager.togglePause();
        check(AutomationManager.pauseRequested(), "Manual pause engages");
        lifecycle.onActivityPaused(game);
        lifecycle.onActivityResumed(game);
        check(AutomationManager.pauseRequested(), "Manual pause stays paused after returning with a live lease");
        AutomationManager.stop();

        Control.walkTo(0.005, 0);
        lifecycle.onActivityPaused(game);
        check(!Control.engine.walking, "A standalone walk still stops on minimize");
        System.out.println("PASS screen resume and Automation Manager progress");
    }
}
