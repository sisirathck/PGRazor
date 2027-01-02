package dev.pgrazor;

import android.os.SystemClock;
import android.view.MotionEvent;
import android.view.Window;

/** Auto incubation must reach the screen policy even when the current screen is not the map. */
public final class ControlEggInventoryTest {
    private static void set(String name,boolean value)throws Exception{
        java.lang.reflect.Field f=Control.class.getDeclaredField(name);f.setAccessible(true);f.set(null,value);
    }
    public static void main(String[] args)throws Exception{
        Control.inventory.enabled = false; // Isolate incubator policy from automatic inventory management.
        for(boolean skip:new boolean[]{false,true})for(boolean incubate:new boolean[]{false,true})for(boolean egg:new boolean[]{false,true}){
            set("skipCutscenes",skip);set("autoIncubate",incubate);set("friendLevelUpLuckyEgg",egg);
            String expected=(incubate?"K7|":"K3|")+(skip?1:0)+"|"+(incubate?1:0)+"|"+(egg?1:0)+(incubate?"|0|1|0":"");
            if(!Control.cutsceneSkipConfig().equals(expected))throw new AssertionError(expected+" got "+Control.cutsceneSkipConfig());
            if(Control.incubatorAllowed())throw new AssertionError("Fixture must not be map-ready");
        }
        set("skipCutscenes",false);set("autoIncubate",false);set("friendLevelUpLuckyEgg",false);
        MultiAccount.busy=true;prompts(true);
        MultiAccount.paused=true;prompts(false);
        MultiAccount.busy=MultiAccount.paused=false;
        ShinyScanner.scanning=true;prompts(true);ShinyScanner.scanning=false;
        set("vgpEnabled",true);prompts(true);set("vgpEnabled",false);
        java.util.Properties p=new java.util.Properties();
        p.setProperty("researchClaimSpecial","true");ResearchSettings.read(p);prompts(true);
        ResearchSettings.read(new java.util.Properties());prompts(false);
        inputIdle();
        System.out.println("PASS egg policy transport: all three raw setting flags preserved, no map-ready dependency");
    }
    private static void prompts(boolean on){
        String value=Control.cutsceneSkipConfig();
        if(!value.equals(on?"K7|0|0|0|0|1|0":"K3|0|0|0"))throw new AssertionError(value);
    }
    private static void inputIdle() throws Exception {
        java.lang.reflect.Field field=Control.class.getDeclaredField("gameInputIdle");
        field.setAccessible(true);
        GameInputIdle input=(GameInputIdle)field.get(null);
        Window window=new Window();
        Window.Callback original=new Window.Callback(){
            public boolean dispatchTouchEvent(MotionEvent event){return true;}
        };
        window.setCallback(original);
        input.attach(window);
        Window.Callback callback=window.getCallback();
        set("vgpEnabled",true);
        prompts(true);
        SystemClock.now+=60_000;
        idlePrompt();
        if(!callback.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_DOWN)))
            throw new AssertionError("Touch was not forwarded");
        SystemClock.now+=120_000;
        prompts(true);
        callback.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_MOVE));
        callback.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_POINTER_UP));
        SystemClock.now+=60_000;
        prompts(true);
        callback.dispatchTouchEvent(new MotionEvent(MotionEvent.ACTION_UP));
        SystemClock.now+=59_999;
        prompts(true);
        SystemClock.now++;
        idlePrompt();
        callback.dispatchGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_SCROLL));
        SystemClock.now+=59_999;
        prompts(true);
        callback.dispatchGenericMotionEvent(new MotionEvent(MotionEvent.ACTION_SCROLL));
        SystemClock.now+=59_999;
        prompts(true);
        SystemClock.now++;
        idlePrompt();
        input.detach(window);
        if(window.getCallback()!=original)throw new AssertionError("Window callback was not restored");
        prompts(true);
    }
    private static void idlePrompt(){
        String value=Control.cutsceneSkipConfig();
        if(!value.equals("K7|0|0|0|0|1|1"))throw new AssertionError(value);
    }
}
