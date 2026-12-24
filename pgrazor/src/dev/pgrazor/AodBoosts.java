package dev.pgrazor;

import java.util.Locale;
import java.util.concurrent.atomic.AtomicLong;

/** A fresh inventory reading authorizes at most one short-lived request. */
final class AodBoosts {
    static final int DAILY_INCENSE=3;
    static final String[] NAMES={"Lucky Egg","Star Piece","Incense","Daily Adventure Incense"};
    enum Availability { WAITING, READY, ACTIVE, EMPTY, OTHER_INCENSE }
    private static final AtomicLong REQUEST_SEQUENCE=new AtomicLong();
    private final int[] count={-1,-1,-1,-1};
    private final long[] seen=new long[4];
    private final long[] stockSeen=new long[4];
    private final boolean[] usable=new boolean[4],missing=new boolean[4];
    // Zero means inactive, -1 active without a reported end time.
    private final long[] end=new long[4];
    private long freshUntil,deadline,serial;
    private int pending=-1,failed=-1;
    private boolean incenseBusy,onMap;

    synchronized void reset(){
        java.util.Arrays.fill(end,0);
        java.util.Arrays.fill(count,-1);
        java.util.Arrays.fill(seen,0);
        java.util.Arrays.fill(missing,false);
        java.util.Arrays.fill(usable,false);
        incenseBusy=onMap=false;
        freshUntil=deadline=0;
        pending=failed=-1;
    }
    synchronized void accept(String data,long now){
        String[] fields=data.split("\\|",-1);
        if(fields.length!=9&&fields.length!=10)return;
        int[] values=new int[fields.length];
        try{
            for(int i=0;i<fields.length;i++)values[i]=Integer.parseInt(fields[i]);
        }catch(NumberFormatException invalid){return;}
        for(int i=0;i<4;i++){
            int stock=values[2*i],seconds=values[2*i+1];
            if(stock< -1||seconds< -1||seconds>86_400)return;
        }
        if(values[8]<0||values[8]>1||(fields.length==10&&(values[9]<0||values[9]>1)))return;
        boolean onMap=fields.length==9||values[9]==1;
        this.onMap=onMap;
        for(int i=0;i<4;i++){
            int stock=values[2*i],seconds=values[2*i+1];
            usable[i]=stock>=0&&seconds==0;
            if(stock>=0){count[i]=stock;stockSeen[i]=now;}
            // One empty poll can occur while switching scenes. A different active
            // incense replaces the previous one immediately.
            boolean replaced=i>=2&&values[2*(5-i)+1]!=0;
            if(seconds==0&&!replaced&&(end[i]>now||end[i]<0)&&!missing[i]){
                missing[i]=true;
                usable[i]=false;
                continue;
            }
            missing[i]=false;
            seen[i]=now;
            if(seconds>0)end[i]=now+seconds*1000L;
            else if(seconds==0||end[i]<=now)end[i]=seconds;
            if(seconds!=0){
                if(pending==i)pending=-1;
                if(failed==i)failed=-1;
            }
        }
        incenseBusy=values[8]!=0||missing[2]||missing[3];
        freshUntil=now+15000;
    }
    private void expire(long now){
        if(pending>=0&&now>=deadline){failed=pending;pending=-1;}
    }
    synchronized boolean available(int i,long now){
        expire(now);
        return now<freshUntil&&onMap&&usable[i]&&pending<0&&count[i]>0&&end[i]==0&&(i<2||!incenseBusy);
    }
    synchronized boolean request(int i,long now){
        if(!available(i,now))return false;
        pending=i;failed=-1;deadline=now+12000;
        serial=REQUEST_SEQUENCE.updateAndGet(previous->Math.max(previous+1,now));
        return true;
    }
    synchronized String config(String settings,long now){
        return config(settings,now,true);
    }
    synchronized String config(String settings,long now,boolean dashboard){
        expire(now);
        return (dashboard?"B4|":"B5|")+(pending+1)+"|"+(pending<0?0:serial)+"|"+settings;
    }
    synchronized void cancelRequest(){
        pending=-1;
    }
    synchronized boolean observingRequest(long now){
        return now<deadline;
    }
    synchronized Availability availability(int i,long now){
        if(now>=freshUntil||!onMap)return Availability.WAITING;
        if(remainingMs(i,now)!=0)return Availability.ACTIVE;
        if(i>=2&&incenseBusy)return Availability.OTHER_INCENSE;
        if(available(i,now))return Availability.READY;
        if(usable[i]&&count[i]==0)return Availability.EMPTY;
        return Availability.WAITING;
    }
    synchronized String stockLabel(int i,long now){
        if(count[i]<0)return "Checking bag…";
        String location=i==DAILY_INCENSE?" available today":" in bag";
        return count[i]+location+(now-stockSeen[i]<15000?"":" · Last known");
    }
    synchronized long remainingMs(int i,long now){
        if(end[i]>now)return end[i]-now;
        if(end[i]<0&&now-seen[i]<120000)return -1;
        return 0;
    }
    synchronized String timer(int i,long now){
        if(end[i]<0&&now-seen[i]<120000)return "—";
        if(end[i]<=now)return "";
        long seconds=(end[i]-now+999)/1000;
        return String.format(Locale.US,"%d:%02d",seconds/60,seconds%60);
    }
    synchronized String status(int i,long now,String offMapReason){
        expire(now);
        if(pending==i)return "Starting…";
        if(end[i]>now)return "Active";
        if(end[i]<0&&now-seen[i]<120000)return "Active · Time unknown";
        if(count[i]<0)return "Inventory not confirmed";
        if(now>=freshUntil)return "Inventory needs refresh";
        if(end[i]!=0)return "Confirming boost has ended";
        if(!usable[i])return "Inventory not confirmed";
        if(count[i]==0)return i==DAILY_INCENSE?"None available today":"None in bag";
        if(pending>=0)return NAMES[pending]+" is starting";
        if(i>=2&&incenseBusy)return "Other incense active";
        if(!onMap)return offMapReason;
        if(failed==i)return "Start unconfirmed";
        return i==DAILY_INCENSE?"Available today":"Ready";
    }
    synchronized String name(int i,long now){
        String name=NAMES[i];
        if(count[i]<0)return name;
        return name+" × "+count[i];
    }
}
