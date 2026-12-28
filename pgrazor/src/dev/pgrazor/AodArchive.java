package dev.pgrazor;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/** One file per run in the current profile. Serialize writes, reads and explicit clears. */
final class AodArchive {
    private AodArchive() {}
    static final ExecutorService IO=Executors.newSingleThreadExecutor(r->{
        Thread t=new Thread(r,"AMOLED history");
        t.setDaemon(true);
        return t;
    });
    static final class Run {
        final String account=AccountProfiles.currentId();
        final long start;
        final boolean managed;
        final File file;
        double[] baseline;
        Run(long start,boolean managed,double[] baseline){
            this.start=start;
            this.managed=managed;
            this.baseline=baseline;
            file=new File(directory(),start+"-"+java.util.UUID.randomUUID()+".json");
        }
    }
    private static volatile Run current;
    private static volatile long next;
    private static volatile String failedAccount;
    private static final long SWITCH_MAX_MS=5*60_000L;
    static final class SwitchView {
        final int mode;
        final boolean pureBlack;
        SwitchView(int mode, boolean pureBlack) {
            this.mode = mode;
            this.pureBlack = pureBlack;
        }
    }
    private static volatile SwitchView pendingView;
    private static volatile boolean manualChoice;

    static boolean verified(String account){
        return AccountProfiles.allowed() && AccountProfiles.currentId().equals(account);
    }

    static synchronized Run liveStandalone(String account){
        Run run=current;
        return run!=null&&!run.managed&&run.account.equals(account)?run:null;
    }

    static synchronized boolean hasLiveStandalone(){
        return liveStandalone(AccountProfiles.currentId())!=null;
    }

    // The switch restarts the game. Only the intended profile may restore this
    // display preference. No statistics, running tasks or account labels cross over.
    private static File switchFile(){
        return new File(Control.application().getFilesDir(),"pgrazor-amoled-switch.json");
    }
    static void prepareSwitch(String destination,int mode,boolean pureBlack){
        if(Control.application()==null)return;
        try{
            File file=switchFile();
            if(mode==0||destination==null||destination.isEmpty()){
                Files.deleteIfExists(file.toPath());
                return;
            }
            write(file,new JSONObject().put("profile",destination).put("mode",mode)
                .put("pureBlack",pureBlack)
                .put("time",System.currentTimeMillis()));
        }catch(Exception error){android.util.Log.w("PGRazor","Could not save AMOLED view for account switch");}
    }
    static SwitchView takeSwitch(File file,String account,long now)throws Exception{
        if(!file.isFile())return null;
        JSONObject state;
        try{state=read(file);}finally{Files.deleteIfExists(file.toPath());}
        long age=now-state.getLong("time");
        int mode=state.optInt("mode");
        return account.equals(state.optString("profile"))&&age>=0&&age<=SWITCH_MAX_MS
            &&(mode==1||mode==2)?new SwitchView(mode,state.optBoolean("pureBlack",false)):null;
    }
    static void loadSwitch(){
        IO.execute(()->{
            try{pendingView=takeSwitch(switchFile(),AccountProfiles.currentId(),System.currentTimeMillis());}
            catch(Exception error){android.util.Log.w("PGRazor","Could not read AMOLED switch state");}
        });
    }
    static void chooseManually(){manualChoice=true;pendingView=null;}
    static void restoreView(){
        SwitchView view=pendingView;
        if(view==null||manualChoice||!Control.accountManagementAllowed()
                ||!verified(AccountProfiles.currentId()))return;
        pendingView=null;
        if(Control.powerMode()==0){
            Control.setPowerMode(view.mode);
            Control.setPureBlackAod(view.pureBlack);
        }
    }

    // AccountProfiles calls this on its I/O thread before launching the restart.
    // The ordered barrier includes the last snapshot queued by quiesceAccounts.
    static void flushForSwitch(){
        save(true);
        try{IO.submit(()->{}).get(3,java.util.concurrent.TimeUnit.SECONDS);}
        catch(InterruptedException e){Thread.currentThread().interrupt();}
        catch(java.util.concurrent.ExecutionException|java.util.concurrent.TimeoutException e){
            android.util.Log.w("PGRazor","AMOLED save still pending at account switch");
        }
    }
    static File directory(){
        if(!verified(AccountProfiles.currentId()))throw new IllegalStateException("Waiting for verified profile");
        return AccountProfiles.file(Control.application(),"amoled-history");
    }
    static boolean writeFailed(){
        return AccountProfiles.currentId().equals(failedAccount);
    }
    static synchronized void begin(long start,boolean managed,double[] baseline){
        if(Control.application()==null||!verified(AccountProfiles.currentId()))return;
        try{
            current=new Run(start,managed,baseline);
            next=android.os.SystemClock.elapsedRealtime()+15000;
        }catch(RuntimeException error){
            current=null;
            failedAccount=AccountProfiles.currentId();
        }
    }
    static synchronized void captureFirstReading(){
        Run run=current;
        if(run!=null&&run.baseline==null&&run.account.equals(AccountProfiles.currentId()))
            run.baseline=SessionStats.snapshotLatest();
    }
    static void tick(){
        if(current!=null&&android.os.SystemClock.elapsedRealtime()>=next)save(false);
    }
    static synchronized void finish(boolean managed){
        if(current!=null&&current.managed==managed)save(true);
    }
    static synchronized void save(boolean end){
        Run run=current;
        if(run==null)return;
        next=android.os.SystemClock.elapsedRealtime()+15000;
        if(end)current=null;
        if(!run.account.equals(AccountProfiles.currentId()))return;
        if(run.baseline==null)run.baseline=SessionStats.snapshotLatest();
        SessionStatsHistory.Change change=SessionStats.since(run.baseline);
        long until=System.currentTimeMillis();
        AodCatches.Snapshot rows=new AodCatches.Snapshot(Control.aodCatches);
        IO.execute(()->{
            try{
                JSONObject out=new JSONObject().put("start",run.start).put("end",until)
                    .put("managed",run.managed).put("finished",end);
                if(change!=null){
                    out.put("xp",Math.round(change.get(SessionStatsHistory.XP)))
                       .put("dust",Math.round(change.get(SessionStatsHistory.DUST)))
                       .put("stops",Math.round(change.get(SessionStatsHistory.STOPS)))
                       .put("km",change.get(SessionStatsHistory.KM));
                }
                out.put("caught",Math.max(rows.caught,change==null?0:Math.round(change.get(SessionStatsHistory.CAUGHT))));
                rows.write(out);
                write(run.file,out);
                if(run.account.equals(failedAccount))failedAccount=null;
            }catch(Exception error){
                failedAccount=run.account;
                android.util.Log.w("PGRazor","Could not save AMOLED session history");
            }
        });
    }
    static void write(File file,JSONObject out)throws IOException{
        File dir=file.getParentFile();
        if(!dir.isDirectory()&&!dir.mkdirs())throw new IOException("History storage unavailable");
        File tmp=new File(dir,file.getName()+".tmp");
        try{
            Files.write(tmp.toPath(),out.toString().getBytes(StandardCharsets.UTF_8));
            Files.move(tmp.toPath(),file.toPath(),StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE);
        }finally{
            Files.deleteIfExists(tmp.toPath());
        }
    }
    static JSONObject read(File file)throws Exception{
        if(file.length()>2_000_000)throw new IOException("Invalid session");
        return new JSONObject(new String(Files.readAllBytes(file.toPath()),StandardCharsets.UTF_8));
    }
    static File[] list(File dir)throws IOException{
        if(!dir.exists())return new File[0];
        Run live=current;
        File[] entries=dir.listFiles(f->f.getName().matches("[0-9]{1,18}-[0-9a-f-]{36}\\.json")
            &&(live==null||!f.equals(live.file)));
        if(entries==null)throw new IOException("History is unavailable");
        Arrays.sort(entries,(a,b)->Long.compare(start(b),start(a)));
        return entries;
    }
    static long start(File file){
        String name=file.getName();
        return Long.parseLong(name.substring(0,name.indexOf('-')));
    }
}
