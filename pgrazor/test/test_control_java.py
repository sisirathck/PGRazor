"""Exercise actual Control feature policy on a JVM, with narrow Android API shells.

These shells do not simulate Android UI/lifecycle behavior. Tests drive foreground
and clock inputs explicitly; device tests remain responsible for scrolling/touch.
Temporary compiler outputs are removed automatically. No Android SDK/device needed.
"""
import os
import re
from pathlib import Path
import shutil
import subprocess
import tempfile
import unittest

ROOT = Path(__file__).resolve().parents[1]
STUBS = {
    "dev/pgrazor/LiveShare.java": "package dev.pgrazor; final class LiveShare { static void tick(){} static void recordCatchJson(String json){} static void recordEncounterJson(String json){} static void recordRaidLobby(String json){} static void noteThrow(String encounterClass){} }",
    "dev/pgrazor/AutoRaid.java": "package dev.pgrazor; public class AutoRaid { public static final int BATTLE_OPTIONS=1; static final String WAIT_FOR_GAME=\"Wait for the game and location to be ready.\"; public static AutoRaidPreferences preferences(){return new AutoRaidPreferences();} static int starts; static int completedCount(){return 0;} static boolean managedCompleted(){return false;} static boolean managedOutOfPasses(){return false;} static boolean safe=true, refuseStart, joinRefused; static String refuseMessage; static long reviewToken(){return starts;} static boolean acknowledgeReview(long token){return token==starts;} public static void suspend(){} static void cancelManagedReturn(){} static void startManaged(AutoRaidPreferences p,boolean rotating){start(p,false);} static boolean joinRefusedForRotation(){return joinRefused;} public static void start(AutoRaidPreferences p,boolean s){if(refuseMessage!=null)throw new IllegalStateException(refuseMessage);if(refuseStart)throw new IllegalStateException(WAIT_FOR_GAME);starts++;} public static void stop(){} public static boolean isScanningNoTarget(){return false;} public static boolean rotationSafe(){return safe;} public static String status(){return \"\";} public static void returnToStart(long s,double a,double b,boolean w){} public static void travel(long s,long t,double a,double b){} public static void reset(){} public static void read(java.util.Properties p){} public static void write(java.util.Properties p){} public static String config(){return null;} public static void tick(boolean b){} static boolean rotationNeedsReview(){return false;} public static boolean running(){return false;} public static void publish(String s){} }",
    "dev/pgrazor/AutoRocket.java": "package dev.pgrazor; public class AutoRocket {static boolean managedNeedsReview(){return false;} static int completedCount(){return 0;} static boolean managedCompleted(){return false;}  public static AutoRocketPreferences preferences(){return new AutoRocketPreferences();} public static void start(AutoRocketPreferences p,boolean s){} public static void stop(){} public static boolean isScanningNoTarget(){return false;} public static int berryOverride(){return 0;} public static void observeCatch(String s){} public static String status(){return \"\";} public static void travel(long s,long t,double a,double b){} public static void reset(){} public static void read(java.util.Properties p){} public static void write(java.util.Properties p){} public static String config(){return null;} public static void tick(boolean b){} static boolean rotationNeedsReview(){return false;} public static boolean running(){return false;} public static boolean pausesVgp(){return false;} public static void publish(String s){} }",
    "dev/pgrazor/AutoMax.java": "package dev.pgrazor; public class AutoMax {static boolean managedNeedsReview(){return false;} static int completedCount(){return 0;} static boolean managedCompleted(){return false;} static boolean managedLowParticles(){return false;}  public static final int BATTLE_OPTIONS=112; public static AutoMaxPreferences preferences(){return new AutoMaxPreferences();} public static void start(AutoMaxPreferences p,boolean s){} public static void stop(){} public static boolean isScanningNoTarget(){return false;} public static int berryOverride(){return 0;} public static void observeMpTotals(String s){} public static String status(){return \"\";} public static void travel(long s,long t,double a,double b){} public static void reset(){} public static void read(java.util.Properties p){} public static void write(java.util.Properties p){} public static String config(){return null;} public static void tick(boolean b){} static boolean rotationNeedsReview(){return false;} public static boolean running(){return false;} public static boolean pausesVgp(){return false;} public static void publish(String s){} }",
    "dev/pgrazor/EzDailies.java": "package dev.pgrazor; public class EzDailies {static boolean incenseActive(){return false;} static void startManaged(int mask){} static boolean managedCompleted(){return false;} static boolean managedAllSkipped(){return false;} static boolean managedMadeProgress(){return false;}  public static boolean passActive(){return false;} public static boolean routeActive; public static void reset(){} public static void accountChanged(){} public static void read(java.util.Properties p){} public static void write(java.util.Properties p){} public static String config(){return null;} public static void tick(boolean b){} public static boolean running(){return false;} public static boolean trainingRunning(){return false;} public static boolean routeRunning(){return routeActive;} public static void publish(String s){} public static int steps(){return 0;} public static void start(int mask){} public static void stop(){} public static String status(){return \"\";} }",
    "dev/pgrazor/StampRally.java": "package dev.pgrazor; public class StampRally { public static void travel(long s,long t,double a,double b){} public static void reset(){} public static String config(){return null;} public static void tick(boolean manual){} public static boolean running(){return false;} public static boolean pausesVgp(){return false;} public static boolean catchesRewards(){return false;} public static boolean runsFromRewards(){return false;} public static void publish(String detail){} }",
    "dev/pgrazor/Friends.java": "package dev.pgrazor; public class Friends {public static void reset(){} public static String config(){return null;} public static void publish(String s){} public static boolean running(){return false;}}",
    "dev/pgrazor/GiftBatchSettings.java": "package dev.pgrazor; public class GiftBatchSettings {static boolean completed(){return false;} static long completedActions(){return 0;} static String status(){return \"\";} public static boolean pinDefault; public static void reset(){} public static void read(java.util.Properties p){} public static void write(java.util.Properties p){} public static boolean fullBagDefault(){return true;} public static boolean pinPostcardsDefault(){return pinDefault;} public static void start(boolean fullBag, boolean pin){} public static void stop(){} public static String config(){return null;} public static void publish(String s){} public static boolean running(){return false;}}",
    "dev/pgrazor/ControlMateoConfigTest.java": """package dev.pgrazor;
public final class ControlMateoConfigTest {
 public static void main(String[] args) {
  Control.setRouteGiftExchange(false);
  EzDailies.routeActive = false; GiftBatchSettings.pinDefault = false;
  if (!"M1|0|0".equals(Control.routeGiftConfig())) throw new AssertionError("default off: " + Control.routeGiftConfig());
  EzDailies.routeActive = true;
  if (!"M1|1|0".equals(Control.routeGiftConfig())) throw new AssertionError("ez dailies route enables Mateo: " + Control.routeGiftConfig());
  GiftBatchSettings.pinDefault = true;
  if (!"M1|1|1".equals(Control.routeGiftConfig())) throw new AssertionError("ez dailies route respects pin flag: " + Control.routeGiftConfig());
  EzDailies.routeActive = false;
  if (!"M1|0|1".equals(Control.routeGiftConfig())) throw new AssertionError("off after ez route: " + Control.routeGiftConfig());
  Control.setRouteGiftExchange(true);
  if (!"M1|1|1".equals(Control.routeGiftConfig())) throw new AssertionError("manual setting on: " + Control.routeGiftConfig());
  System.out.println("PASS: real Control Mateo config");
 }
}""",
    'dev/pgrazor/events/EventSettings.java': 'package dev.pgrazor.events; public final class EventSettings {public static boolean vgpSafari, autoSafari; public static boolean wildVgpSafari(android.app.Application app){return vgpSafari;} public static boolean wildAutoBallSafari(android.app.Application app){return autoSafari;} public static boolean boxCollectorEnabled(android.app.Application app){return false;} public static void publishBoxCollectorCapability(boolean value){}}',
    'android/content/Context.java': 'package android.content; public class Context {public static final String NOTIFICATION_SERVICE="notification";}',
    'android/content/Intent.java': 'package android.content; public class Intent { public String getStringExtra(String name){return null;} }',
    'android/app/Activity.java': '''package android.app;
public class Activity extends android.content.Context {
 public boolean finishing, destroyed;
 public boolean isFinishing(){return finishing;} public boolean isDestroyed(){return destroyed;}
 public android.content.Intent getIntent(){return null;}
 public android.view.Window getWindow(){return null;}
}''',
    'android/view/Window.java': '''package android.view;
public class Window {
 public interface Callback {
  default boolean dispatchTouchEvent(MotionEvent e){return false;}
  default boolean dispatchGenericMotionEvent(MotionEvent e){return false;}
  default void onWindowFocusChanged(boolean focused){}
 }
 private Callback callback=new Callback(){};
 public Callback getCallback(){return callback;}
 public void setCallback(Callback value){callback=value;}
}''',
    'android/view/MotionEvent.java': '''package android.view;
public class MotionEvent {
 public static final int ACTION_DOWN=0,ACTION_UP=1,ACTION_MOVE=2,ACTION_CANCEL=3,ACTION_POINTER_UP=6,
  ACTION_SCROLL=8,ACTION_BUTTON_PRESS=11,ACTION_BUTTON_RELEASE=12;
 private final int action;
 public MotionEvent(int action){this.action=action;}
 public int getActionMasked(){return action;}
 public int getButtonState(){return action==ACTION_BUTTON_PRESS?1:0;}
}''',
    'android/app/Application.java': '''package android.app;
public class Application {
 public Object getContentResolver(){return null;}
 public java.io.File getCacheDir(){throw new UnsupportedOperationException("Cache not exercised");}
 public java.io.File getFilesDir(){throw new UnsupportedOperationException("Files not exercised");}
 public java.io.File getExternalFilesDir(String type){return null;}
 public int checkSelfPermission(String permission){return 0;}
 public Object getSystemService(String name){return null;}
 public void registerActivityLifecycleCallbacks(ActivityLifecycleCallbacks c){}
 public interface ActivityLifecycleCallbacks {
  void onActivityResumed(Activity a); void onActivityPaused(Activity a); void onActivityDestroyed(Activity a);
  void onActivityCreated(Activity a,android.os.Bundle b); void onActivityStarted(Activity a);
  void onActivityStopped(Activity a); void onActivitySaveInstanceState(Activity a,android.os.Bundle b);
 }
}''',
    'android/os/Bundle.java': 'package android.os; public class Bundle {}',
    'android/os/Looper.java': 'package android.os; public class Looper {public static Looper getMainLooper(){return new Looper();}}',
    'android/os/Handler.java': '''package android.os;
public class Handler {
 // Posted work runs only when a test drains it explicitly.
 public static final java.util.List<Runnable> queue=new java.util.ArrayList<>();
 public static final java.util.List<Runnable> delayed=new java.util.ArrayList<>();
 public static boolean accept=true;
 public Handler(Looper l){}
 public boolean post(Runnable r){if(accept)queue.add(r);return accept;}
 public boolean postDelayed(Runnable r,long ms){
  if(ms!=android.view.ViewConfiguration.getDoubleTapTimeout())throw new AssertionError("Wrong tap timeout");
  if(accept)delayed.add(r);return accept;
 }
 public static void drain(){while(!queue.isEmpty())queue.remove(0).run();}
}''',
    'android/widget/Toast.java': '''package android.widget;
public class Toast {
 public static final int LENGTH_SHORT=0, LENGTH_LONG=1;
 public static final java.util.List<Toast> made=new java.util.ArrayList<>();
 public static boolean fail;
 public final android.content.Context context; public final CharSequence text; public boolean shown, cancelled;
 private Toast(android.content.Context c,CharSequence t){context=c;text=t;}
 public static Toast makeText(android.content.Context c,CharSequence t,int d){
  if(fail)throw new IllegalStateException("toast unavailable");
  if(c==null)throw new NullPointerException("context");
  Toast toast=new Toast(c,t);made.add(toast);return toast;
 }
 public void show(){shown=true;} public void cancel(){cancelled=true;}
}''',
    'android/os/SystemClock.java': '''package android.os;
public class SystemClock {public static volatile long now=1000; public static long elapsedRealtime(){return now;}}''',
    'android/os/StrictMode.java': '''package android.os;
public class StrictMode {
 public static class ThreadPolicy {}
 public static ThreadPolicy allowThreadDiskWrites(){return new ThreadPolicy();}
 public static ThreadPolicy allowThreadDiskReads(){return new ThreadPolicy();}
 public static void setThreadPolicy(ThreadPolicy p){}
}''',
    'android/util/Log.java': '''package android.util;
public class Log {
 public static final java.util.List<String> lines=new java.util.ArrayList<>();
 public static int i(String tag,String text){lines.add(text);return 0;}
 public static int w(String tag,String text){lines.add(text);return 0;}
 public static int e(String tag,String text,Throwable error){throw new AssertionError(text,error);}
}''',
    'android/util/AtomicFile.java': '''package android.util;
public class AtomicFile {
 private final java.io.File file; public AtomicFile(java.io.File file){this.file=file;}
 public java.io.FileOutputStream startWrite() throws java.io.IOException {return new java.io.FileOutputStream(file);}
 public java.io.FileInputStream openRead() throws java.io.IOException {return new java.io.FileInputStream(file);}
 public void finishWrite(java.io.FileOutputStream out){try{out.close();}catch(java.io.IOException e){throw new RuntimeException(e);}} public void failWrite(java.io.FileOutputStream out){}
}''',
    'android/os/Build.java': '''package android.os;
public class Build {public static class VERSION {public static final int SDK_INT=34;}}''',
    'android/content/pm/PackageManager.java': '''package android.content.pm;
public class PackageManager {public static final int PERMISSION_GRANTED=0;}''',
    'android/view/ViewConfiguration.java': '''package android.view;
public class ViewConfiguration {
 public static ViewConfiguration get(android.content.Context context){return new ViewConfiguration();}
 public static int getDoubleTapTimeout(){return 300;}
 public int getScaledDoubleTapSlop(){return 80;}
}''',
    'android/R.java': '''package android;
public final class R {public static final class drawable {public static final int stat_notify_sync=0x1080000;}}''',
    'android/app/NotificationChannel.java': '''package android.app;
public class NotificationChannel {public NotificationChannel(String id,CharSequence name,int importance){}}''',
    'android/app/Notification.java': '''package android.app;
public class Notification {
 public static class Builder {
  public Builder(Application context,String channelId){}
  public Builder setSmallIcon(int icon){return this;}
  public Builder setContentTitle(CharSequence title){return this;}
  public Builder setContentText(CharSequence text){return this;}
  public Builder setAutoCancel(boolean value){return this;}
  public Notification build(){return new Notification();}
 }
}''',
    'android/app/NotificationManager.java': '''package android.app;
public class NotificationManager {
 public static final int IMPORTANCE_LOW=2;
 public void createNotificationChannel(NotificationChannel channel){}
 public void notify(int id,Notification notification){}
}''',
    'dev/pgrazor/AccountProfiles.java': """package dev.pgrazor;
public class AccountProfiles {
 public static final String LOCATION_FILE="pgrazor-location-state-v1.txt";
 public static void init(android.app.Application app){}
 public static boolean allowed(){return true;}
 static String verifiedProfile="first";
 static String currentId(){return verifiedProfile;}
 static boolean globalLocation(){return true;}
 static AccountProfileStore store(){return new AccountProfileStore();}
 static boolean matchesAutomationIdentity(String profile){return verifiedProfile.equals(profile);}
 public static void level(int value){}
 public static java.io.File file(android.app.Application app,String name){return new java.io.File(app.getFilesDir(),name);}
 public static String command(){return "";}
 public static String[] commandSnapshot(){return new String[]{"", "0"};}
 public static void identity(String id,String name){}
 public static void support(boolean ready){}
 public static void sessionEnded(){}
 public static void logoutComplete(){}
 public static void logoutFailed(){} static void signInResetComplete(){} static void sessionSaved(){}
}""",
    'dev/pgrazor/Pad.java': '''package dev.pgrazor;
public class Pad {boolean keepsAod(){return false;} boolean stopForPill(){return false;} void restoreAod(){} public final android.app.Activity activity; public Pad(android.app.Activity a){activity=a;latest=this;} public void close(){} public void openSettings(){} public void openSniper(){sniperOpens++;} public int sniperOpens; public void confirmStopRoute(){} public void confirmMapTeleport(double lat,double lon,int mode,int epoch){teleports++;destination=lat;} public void holdReady(){}
 public int teleports; public double destination;
 public static class Screen {}
 public static Pad latest;
 public Screen screen;
 public Screen saveScreen(){return screen;}
 public void restoreScreen(Screen saved){screen=saved;}
}''',
    'dev/pgrazor/LogActivity.java': 'package dev.pgrazor; public class LogActivity extends android.app.Activity {}',
    'dev/pgrazor/BatchEvolutionSettings.java': 'package dev.pgrazor; public final class BatchEvolutionSettings { public static String config(){return "1|0|0|Evolve";} public static boolean enabled(){return false;} public static void reset(){} public static void publish(String s){} }',
    'dev/pgrazor/PokemonDumpSettings.java': 'package dev.pgrazor; public final class PokemonDumpSettings { public static String config(){return "";} public static void reset(){} public static void publish(String s){} }',
    'dev/pgrazor/AccountSwitcher.java': '''package dev.pgrazor;
final class AccountSwitcher {
 static String selected = "first", requested, token;
 static final android.content.SharedPreferences store = new android.content.SharedPreferences();
 static String current(){return selected;}
 static void reset(){}
 static boolean ready(){return true;}
 static void cancel(String owner){requested=null;}
 static boolean pending(String owner){return requested!=null;}
 static void tick(){}
 static boolean request(String owner,String id){requested=id;return true;}
 static boolean usable(String id){return true;}
 static android.content.SharedPreferences runStore(String name){return store;}
 static AccountProfileStore.Profile profile(String id){
  for(AccountProfileStore.Profile profile:new AccountProfileStore().list()) if(profile.id.equals(id)) return profile;
  return null;
 }
}''',
    'dev/pgrazor/AccountProfileStore.java': '''package dev.pgrazor;
final class AccountProfileStore {
 static final class Profile {
  final String id, label, trainer;
  Profile(String name){id=label=trainer=name;}
 }
 java.util.List<Profile> list(){return java.util.Arrays.asList(new Profile("first"),new Profile("second"),new Profile("third"));}
}''',
    'dev/pgrazor/AccountRestartActivity.java': '''package dev.pgrazor;
final class AccountRestartActivity {
 static boolean launch(android.app.Activity activity, boolean switchSession, String token){
  AccountSwitcher.token=token;
  return activity!=null;
 }
}''',
    'dev/pgrazor/AmProfileStatsStore.java': '''package dev.pgrazor;
final class AmProfileStatsStore {
 static int completed;
 static void resetAll(){completed=0;}
 static void recordCompletedRun(String id,String label){completed++;}
}''',
    'android/content/SharedPreferences.java': '''package android.content;
public final class SharedPreferences {
 private final java.util.Map<String,Object> data=new java.util.HashMap<>();
 public String getString(String key,String fallback){return (String)data.getOrDefault(key,fallback);}
 public boolean getBoolean(String key,boolean fallback){return (Boolean)data.getOrDefault(key,fallback);}
 public int getInt(String key,int fallback){return (Integer)data.getOrDefault(key,fallback);}
 public long getLong(String key,long fallback){return (Long)data.getOrDefault(key,fallback);}
 public boolean contains(String key){return data.containsKey(key);}
 public Editor edit(){return new Editor();}
 public final class Editor {
  private final java.util.Map<String,Object> changes=new java.util.HashMap<>();
  public Editor putString(String key,String value){changes.put(key,value);return this;}
  public Editor putBoolean(String key,boolean value){changes.put(key,value);return this;}
  public Editor putInt(String key,int value){changes.put(key,value);return this;}
  public Editor putLong(String key,long value){changes.put(key,value);return this;}
  public Editor remove(String key){changes.put(key,null);return this;}
  public boolean commit(){changes.forEach((key,value)->{if(value==null)data.remove(key);else data.put(key,value);});return true;}
 }
}''',
    'android/provider/Settings.java': '''package android.provider;
public final class Settings {
 public static final class Global {
  public static final String BOOT_COUNT="boot_count";
  public static int getInt(Object resolver,String name,int fallback){return 1;}
 }
}''',
    'dev/pgrazor/TimeZoneLookup.java': 'package dev.pgrazor; final class TimeZoneLookup { static String zoneId(double lat,double lon){return "UTC";} }',
    'dev/pgrazor/PipMode.java': 'package dev.pgrazor; final class PipMode { static boolean keeps(android.app.Activity activity){return false;} }',
    'dev/pgrazor/MultiAccount.java': 'package dev.pgrazor; public final class MultiAccount { public enum Kind { RAID, GYM } static boolean paused,busy; static boolean blocks(Kind k){return busy;} public static boolean running(Kind k){return paused||busy;} static boolean raidPaused(){return paused;} public static void tick(){} public static boolean running(){return busy||paused;} }',
    'dev/pgrazor/PtcImport.java': 'package dev.pgrazor; public final class PtcImport { public static void tick(){} public static int signInMode(){return 0;} public static void signInMessage(){} public static void signedInWithoutTrainer(boolean now){} public static String setupName(){return \"\";} public static boolean settingUp(){return false;} public static void setupEvent(String d){} public static void caught(){} }',
    'dev/pgrazor/Trade.java': 'package dev.pgrazor; public final class Trade { public static boolean running(){return false;} public static String config(){return null;} public static void reset(){} public static void publish(String s){} }',
    'dev/pgrazor/TrainerTeam.java': 'package dev.pgrazor; class TrainerTeam { static TrainerTeam pending(){return null;} static void reset(){} static String config(){return null;} static void publish(String s){} }',
    'dev/pgrazor/OneShotAutomation.java': '''package dev.pgrazor;
public final class OneShotAutomation {
 public static boolean birdHold;
 public static boolean birdPausesWalk(){return birdHold;}
 static boolean incenseRunning(){return false;}
 public static void birdGameError(){}
 public static void reset(){} public static boolean enabled(){return false;}
 public static String config(){return "1|0|0|0|0|0|0|0";}
 public static void tick(boolean joystickHeld){} public static boolean idleBlocked(){return false;}
 public static void publish(String kind,String detail){}
}''',
    'dev/pgrazor/BuddyEmotionSettings.java': """package dev.pgrazor;
public final class BuddyEmotionSettings {
 private static final BuddyEmotionPreferences prefs=new BuddyEmotionPreferences();
 public static String config(){return prefs.config();} public static String history(){return "";}
 public static boolean enabled(){return prefs.enabled();} public static void publish(String detail){}
 public static void read(java.util.Properties p){prefs.read(p);} public static void write(java.util.Properties p){prefs.write(p);}
}""",
    'dev/pgrazor/GymAutomationSettings.java': '''package dev.pgrazor;
public final class GymAutomationSettings {
 private static final GymAutomationPreferences prefs=new GymAutomationPreferences();
 public static String config(){return prefs.config();}
 public static String autoGymConfig(boolean deploy,boolean feed){return prefs.autoGymConfig(deploy,feed,false);}
 public static String autoGymConfig(boolean deploy,boolean feed,boolean fallback){return prefs.autoGymConfig(deploy,feed,fallback,false);}
 public static boolean enabled(){return prefs.deploy()||prefs.feed();}
 public static void publish(String detail){}
 public static void read(java.util.Properties p){prefs.read(p);}
 public static void write(java.util.Properties p){prefs.write(p);}
}''',
    'dev/pgrazor/CatchChance.java': '''package dev.pgrazor;
public final class CatchChance {
 public static void publish(String detail){}
}''',
    'dev/pgrazor/SessionStats.java': '''package dev.pgrazor;
public final class SessionStats {
 public static void publish(String detail){}
 static void publishCatchDust(int dust){}
 static boolean amoledOpen(){return false;}
 static String amoledCheckpoint(long now){return "";}
}''',
    'dev/pgrazor/ResearchSettings.java': '''package dev.pgrazor;
public final class ResearchSettings {
 private static final ResearchPreferences prefs=new ResearchPreferences();
 static boolean automating(){return prefs.automating();}
 public static String config(){return prefs.config();}
 public static void publish(String detail){}
 public static void read(java.util.Properties p){prefs.read(p);}
 public static void write(java.util.Properties p){prefs.write(p);}
}''',
    'dev/pgrazor/ShinyScanner.java': '''package dev.pgrazor;
public final class ShinyScanner {
 static boolean scanning;
 public static boolean enabled(){return scanning;}
 public static String config(){return "N3|1|0|700|2|8000|0|1|0|";}
 static void setTarget(boolean visible,double x,double y){}
 public static void publish(String detail){}
 public static void read(java.util.Properties p){}
 public static void write(java.util.Properties p){}
}''',
    'dev/pgrazor/ShinyGate.java': '''package dev.pgrazor;
public final class ShinyGate {
 static void marks(String detail){}
}''',
    'dev/pgrazor/RewardToast.java': '''package dev.pgrazor;
public final class RewardToast {
 static void show(String detail){}
}''',
    'dev/pgrazor/AreaRing.java': '''package dev.pgrazor;
public final class AreaRing {
 static void show(String detail){}
 static void scooped(String detail){}
}''',
    'dev/pgrazor/ShundoSniper.java': '''package dev.pgrazor;
public final class ShundoSniper {
 public static boolean active(){return false;}
 static boolean dark(){return false;}
 static ShundoSniperPreferences snapshotPreferences(){return new ShundoSniperPreferences();}
 static String startFromManager(android.app.Application c,ShundoSniperPreferences p){return null;}
 static void stopFromManager(){}
 static boolean managedCompleted(){return false;}
 static boolean managedMadeProgress(){return false;}
 static void observeCatch(String detail){}
 static String statusText(){return "";}
 public static String config(){return "S1|0|0";}
 public static void publish(String detail){}
 public static void read(java.util.Properties p){}
 public static void write(java.util.Properties p){}
}''',
    'dev/pgrazor/SmartCatchSettings.java': '''package dev.pgrazor;
public final class SmartCatchSettings {
 private static final SmartCatchPreferences prefs=new SmartCatchPreferences();
 private static final VgpTriggerPreferences triggers=new VgpTriggerPreferences();
 public static boolean gymSpinActive(){return prefs.enabled()&&prefs.spinGyms()&&Control.vgpEnabled();}
 public static String config(){return prefs.config();}
 static String config(boolean managed){return prefs.config(managed);}
 static int speed(){return prefs.speed();}
 static boolean shinyOnly(){return prefs.shinyOnly();}
 static boolean backgroundOnly(){return prefs.backgroundOnly();}
 static boolean premiumIv(){return prefs.premiumIv();} static boolean premiumRare(){return prefs.premiumRare();} static int maxBall(){return prefs.maxBall();}
 static boolean vgpHeld(){return false;}
 static String vgpHeldStatus(){return "";}
 static String vgpHeldStatus(int wanted){return "";}
 static int vgpHeldLanes(){return 0;}
 public static void read(java.util.Properties p){prefs.read(p);triggers.read(p);}
 public static void write(java.util.Properties p){prefs.write(p);triggers.write(p);}
}''',
    # Shells for collaborators whose real sources pull in Android UI/network far beyond Control's
    # narrow use of them. Control only references the members shelled here; policy is never exercised
    # through these, so they return inert values. BerryPriority/MapTapSequence/CooldownState compile
    # from real source below because they are pure Java with exercised behavior.
    'dev/pgrazor/Cooldown.java': '''package dev.pgrazor;
public final class Cooldown {
 // Tests drive the estimated cooldown explicitly; defaults match the previous inert shell.
 public static long remaining=0;
 public static final java.util.List<String> recorded=new java.util.ArrayList<>();
 public static void init(android.app.Application app){}
 public static void flush() throws java.io.IOException {}
 public static long remaining(){return remaining;}
 public static void record(String action){recorded.add(action);}
 static void noteCatch(String json){}
}''',
    'dev/pgrazor/GoogleBrowserAuth.java': '''package dev.pgrazor;
public final class GoogleBrowserAuth {
 public static void onHostResumed(android.app.Activity activity){}
 public static void onHostPaused(android.app.Activity activity){}
}''',
    'dev/pgrazor/GoogleAuthActivity.java': 'package dev.pgrazor; public class GoogleAuthActivity extends android.app.Activity {}',
}


def java_tools():
    candidates = []
    if os.environ.get('JAVA_HOME'):
        candidates.append(Path(os.environ['JAVA_HOME']) / 'bin')
    found = shutil.which('javac')
    if found:
        candidates.append(Path(found).parent)
    if os.name == 'nt':
        candidates.extend(sorted(Path('C:/Program Files/Eclipse Adoptium').glob('jdk-*/bin'), reverse=True))
    suffix = '.exe' if os.name == 'nt' else ''
    for folder in candidates:
        compiler, runtime = folder / ('javac' + suffix), folder / ('java' + suffix)
        if compiler.is_file() and runtime.is_file():
            return compiler, runtime
    raise unittest.SkipTest('A JDK is required to run actual Control policy tests')


class ControlJavaTests(unittest.TestCase):
    def test_quick_summary_policy_and_location_isolation(self):
        compiler, runtime = java_tools()
        with tempfile.TemporaryDirectory(prefix='pgrazor-control-test-') as directory:
            work = Path(directory)
            sources = []
            for relative, text in STUBS.items():
                source = work / relative
                source.parent.mkdir(parents=True, exist_ok=True)
                source.write_text(text, encoding='utf-8')
                sources.append(source)
            sources.extend(ROOT / 'src/dev/pgrazor' / name for name in (
                'Control.java', 'SmartItems.java', 'AutomationManager.java', 'AutomationManagerPlan.java', 'AutomationManagerVisit.java', 'AutomationManagerMultiAccount.java', 'AutomationStepRegistry.java', 'AutomationManagerPreferences.java', 'AutoTagPreferences.java',
                'AutoWalkDynamic.java', 'AutoWalkPlanner.java',
                'RocketLineups.java', 'RaidLineup.java', 'AutoRaidPreferences.java', 'AutoRocketPreferences.java', 'AutoMaxPreferences.java', 'ShundoSniperPreferences.java', 'AutoRoutePreferences.java', 'StepBoostPreferences.java',
                'MapCatchStatus.java', 'MotionEngine.java', 'MotionLoop.java', 'LocationState.java', 'GameRoutesController.java',
                'CameraHeadingState.java', 'CameraSteering.java', 'JoystickVisibilityState.java',
                'BerryPriority.java', 'MapTapSequence.java', 'CooldownState.java', 'BattleFeed.java', 'GameInputIdle.java',
                'VgpController.java', 'CatchOutcomeController.java', 'OverlayLayerState.java', 'SettingsWriter.java', 'SmartCatchPreferences.java', 'VgpTriggerPreferences.java', 'SessionStatsHistory.java', 'AutoGym.java', 'AutoGymPreferences.java', 'DefenderGoal.java', 'LocalTimeClock.java', 'GymAutomationPreferences.java', 'BuddyEmotionPreferences.java', 'ResearchPreferences.java',
                'NearbyController.java', 'NearbyData.java', 'NearbyMerger.java', 'NearbyItem.java', 'NearbyCombiner.java', 'PokemonTypes.java'))
            sources.extend([ROOT / 'test/ControlWildEventTest.java', ROOT / 'test/ControlEggInventoryTest.java', ROOT / 'test/ControlAdventureSyncTest.java', ROOT / 'test/ControlLogRetentionTest.java', ROOT / 'test/ControlQuickSummaryTest.java',ROOT / 'test/ControlQuickBallTest.java',
                            ROOT / 'test/ControlQuickBallOutcomeTest.java',ROOT / 'test/ControlSettingsTest.java',
                            ROOT / 'test/VgpControllerTest.java',ROOT / 'test/CooldownTest.java',ROOT / 'test/ControlCooldownTest.java',
                            ROOT / 'test/ControlSettingsReloadTest.java',ROOT / 'test/ControlItemCatalogTest.java',ROOT / 'test/ControlIdleWalkingTest.java',ROOT / 'test/ControlJoystickVisibilityTest.java',ROOT / 'test/ControlHiddenOverlayTest.java'])
            sources.append(ROOT / 'test/ControlMapTapTest.java')
            sources.append(ROOT / 'test/ControlScreenResumeTest.java')
            sources.append(ROOT / 'test/MotionLoopTest.java')
            sources.extend(ROOT / 'test' / name for name in (
                'AutomationManagerTest.java', 'AutomationManagerPlanTest.java', 'AutomationManagerMultiAccountTest.java'))
            classes = work / 'classes'
            sdk = Path(os.environ.get('ANDROID_HOME', str(Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')))
            json_sources = sorted((sdk / 'sources').glob('android-*/org/json'), reverse=True)
            if not json_sources:
                self.skipTest('Android SDK JSON sources unavailable')
            for original in json_sources[0].glob('*.java'):
                text = original.read_text(encoding='utf-8')
                text = re.sub(r'^import (?:static )?(?:android\.|libcore\.).*;\s*$', '', text, flags=re.M)
                text = re.sub(r'@(?:UnsupportedAppUsage|SystemApi|NonNull|Nullable)(?:\([^)]*\))?\s*', '', text)
                target = work / original.name
                target.write_text(text, encoding='utf-8')
                sources.append(target)
            compiled = subprocess.run([str(compiler), '-encoding', 'UTF-8', '-d', str(classes),
                                       *map(str, sources)], capture_output=True, text=True, timeout=30)
            self.assertEqual(compiled.returncode, 0, compiled.stdout + compiled.stderr)
            with self.subTest(policy='AOD battery'):
                battery = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlSettingsTest', 'aod-battery'],
                                         capture_output=True, text=True, timeout=15)
                self.assertEqual(battery.returncode, 0, battery.stdout + battery.stderr)
            manager = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.AutomationManagerTest'],
                                     capture_output=True, text=True, timeout=15)
            self.assertEqual(manager.returncode, 0, manager.stdout + manager.stderr)
            for suite in ('AutomationManagerPlanTest', 'AutomationManagerMultiAccountTest'):
                with self.subTest(suite=suite):
                    verified = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.' + suite],
                                              capture_output=True, text=True, timeout=15)
                    self.assertEqual(verified.returncode, 0, verified.stdout + verified.stderr)
            taps = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlMapTapTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(taps.returncode, 0, taps.stdout + taps.stderr)
            wild = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlWildEventTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(wild.returncode, 0, wild.stdout + wild.stderr)
            mateo = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlMateoConfigTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(mateo.returncode, 0, mateo.stdout + mateo.stderr)
            self.assertIn('PASS: real Control Mateo config', mateo.stdout)
            egg = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlEggInventoryTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(egg.returncode, 0, egg.stdout + egg.stderr)
            adventure = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlAdventureSyncTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(adventure.returncode, 0, adventure.stdout + adventure.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlLogRetentionTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlQuickSummaryTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS: real Control summary', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlQuickBallTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS: real Control ball', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlQuickBallOutcomeTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS: real Control ball outcome', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.VgpControllerTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS: real Control VGP', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.CooldownTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS cooldown', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlCooldownTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlItemCatalogTest'],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlIdleWalkingTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.MotionLoopTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlJoystickVisibilityTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlHiddenOverlayTest'], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS hidden overlay', tested.stdout)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlScreenResumeTest', str(work)], capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)
            self.assertIn('PASS screen resume',tested.stdout)
            for phase in ('save','load'):
                tested=subprocess.run([str(runtime),'-cp',str(classes),'dev.pgrazor.ControlSettingsTest',phase,str(work)],capture_output=True,text=True,timeout=15)
                self.assertEqual(tested.returncode,0,tested.stdout+tested.stderr)
            tested = subprocess.run([str(runtime), '-cp', str(classes), 'dev.pgrazor.ControlSettingsReloadTest',str(work)],
                                    capture_output=True, text=True, timeout=15)
            self.assertEqual(tested.returncode, 0, tested.stdout + tested.stderr)


if __name__ == '__main__':
    unittest.main()
