package dev.pgrazor;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Set;

/** A snapshot belongs to one account and one game-local date. No wallet balance is used. */
final class DefenderGoal {
    static final int CAP=50;
    // Display-only fallback. Never supply synthetic gym IDs to deployment decisions.
    private long[] todayTimers=new long[0];
    private int[] todaySpecies=new int[0];
    private long todayAt;
    private boolean bagRead,emptyConfirmed;
    synchronized void observeCoins(String day,int coins){
        if(!key.equals(day)){clear();key=day;}
        if(coins>=0&&coins<=CAP&&coins>earned)earned=coins;
    }
    synchronized void displayTimers(String day,String timers,String species,long now){
        if(!key.equals(day))return;
        String[] parts=timers.isEmpty()?new String[0]:timers.split(",");
        if(parts.length>20)return;
        long[] ages=new long[parts.length];
        for(int i=0;i<ages.length;i++)if((ages[i]=timer(parts[i]))<0)return;
        todaySpecies=new int[ages.length];
        String[] ids=species.split(",");
        if(ids.length==ages.length)for(int i=0;i<ids.length;i++){
            try{todaySpecies[i]=Integer.parseInt(ids[i]);}catch(NumberFormatException ignored){}
        }
        emptyConfirmed=ages.length==0;
        todayTimers=ages;
        todayAt=now;
    }
    private int earned=-1;
    private long confirmedAt,sampledAt,checkedAt,previousAt;
    private long[] seconds=new long[0],previous;
    private Set<String> gyms=new HashSet<>();
    private String key="";
    private int previousCoins=-1;
    private boolean current;
    private final java.util.LinkedHashMap<String,Defender> roster=new java.util.LinkedHashMap<>();
    private static final class Defender {
        final int dex;
        final long start;
        Defender(int dex,long start){this.dex=dex;this.start=start;}
    }
    static final class Display {
        int count=-1,earned=-1,total=-1;
        int[] species=new int[0];
        String[] durations=new String[0];
        long[] ages=new long[0];
        int[] coins=new int[0];
    }
    static int estimatedCoins(long age){
        if(age<0)return -1;
        return (int)Math.min(CAP,age/600);
    }
    static String duration(long age){
        if(age<0)return "—";
        return String.format(java.util.Locale.US,"%02d:%02d:%02d",age/3600,age/60%60,age%60);
    }
    // Retain the time origin by Pokémon ID. Inventory duration may be frozen
    // between server updates, and the order may change after a return.
    private void updateRoster(String rows,long now,boolean direct){
        java.util.LinkedHashMap<String,Defender> next=new java.util.LinkedHashMap<>();
        for(String row:rows.split(",")){
            String[] parts=row.split(":");
            if(parts.length!=3)continue;
            try{
                int dex=Integer.parseInt(parts[1]);
                long age=Long.parseLong(parts[2]);
                Defender old=roster.get(parts[0]);
                long start=age<0||age>3155760000L?Long.MAX_VALUE:now-age*1000;
                if(old!=null&&(!direct||start==Long.MAX_VALUE))start=Math.min(old.start,start);
                if(next.size()<20)next.put(parts[0],new Defender(dex,start));
            }catch(NumberFormatException ignored){}
        }
        roster.clear();roster.putAll(next);
    }
    synchronized Display display(String day,long now){
        Display d=new Display();
        if(day.isEmpty()||!key.equals(day))return d;
        d.earned=earned;
        if(earned==CAP)d.total=CAP;
        boolean freshBag=bagRead&&now>=checkedAt&&now-checkedAt<=90000;
        // The normal Today refresh interval is ten minutes, independent of bag polling.
        boolean timedCard=todayTimers.length>0&&now>=todayAt&&now-todayAt<=630000;
        boolean missingTimes=roster.size()!=gyms.size();
        for(Defender member:roster.values())if(member.start==Long.MAX_VALUE)missingTimes=true;
        if(timedCard&&(!freshBag||gyms.isEmpty()||(missingTimes&&todayTimers.length==gyms.size()&&!current))){
            long elapsed=Math.max(0,(now-todayAt)/1000);
            d.total=projected(earned,todayTimers,elapsed);
            d.count=todayTimers.length;
            d.species=todaySpecies.clone();
            d.ages=new long[d.count];
            d.coins=new int[d.count];
            d.durations=new String[d.count];
            for(int i=0;i<d.count;i++){
                long age=todayTimers[i]+elapsed;
                d.ages[i]=age;
                d.coins[i]=estimatedCoins(age);
                d.durations[i]=duration(age);
            }
            return d;
        }
        // A complete inventory scan can be empty even when Today omits the gym card.
        // Active Today timers above still take precedence over missing fort IDs.
        if(gyms.isEmpty()&&emptyConfirmed&&now>=todayAt&&now-todayAt<=630000){
            d.count=0;
            return d;
        }
        if(!freshBag)return d;
        d.count=gyms.size();
        boolean fresh=current&&now-confirmedAt<=630000;
        if(fresh){
            d.total=projected(earned,seconds,(now-sampledAt)/1000);
        }
        d.species=new int[d.count];d.ages=new long[d.count];d.coins=new int[d.count];d.durations=new String[d.count];
        boolean identified=!missingTimes;
        // Keep unmatched deployment times anonymous.
        boolean anonymous=!identified&&fresh&&seconds.length==d.count;
        int i=0;
        if(!anonymous)for(Defender member:roster.values()){
            if(i==d.count)break;
            d.species[i]=member.dex;
            long age=member.start>now?-1:(now-member.start)/1000;
            d.ages[i]=age;
            d.coins[i]=estimatedCoins(age);
            d.durations[i++]=duration(age);
        }
        long elapsed=Math.max(0,(now-sampledAt)/1000);
        for(;i<d.count;i++){
            long age=anonymous?seconds[i]+elapsed:-1;
            d.ages[i]=age;
            d.coins[i]=estimatedCoins(age);
            d.durations[i]=duration(age);
        }
        return d;
    }

    static int projected(int earned,long[] seconds,long elapsed){
        if(earned<0)return -1;
        long total=earned;
        for(long age:seconds)total+=(age+Math.max(0,elapsed))/600;
        return (int)Math.min(CAP,total);
    }
    // Resolve ambiguous two-field timers only after observing a seconds tick.
    static long timer(String s){
        if(!s.matches("[0-9]{1,5}:[0-5][0-9](:[0-5][0-9])?"))return -1;
        long n=0;
        for(String part:s.split(":"))n=n*60+Long.parseLong(part);
        return n;
    }
    synchronized void clear(){
        emptyConfirmed=false;bagRead=false;todayTimers=new long[0];
        current=false;earned=-1;previous=null;gyms.clear();roster.clear();key="";seconds=new long[0];
    }
    synchronized void observe(String accountDay,String ids,int coins,String timers,long now){
        observe(accountDay,ids,coins,timers,now,false);
    }
    synchronized void observe(String accountDay,String ids,int coins,String timers,long now,boolean direct){
        observe(accountDay,ids,coins,timers,now,direct,"");
    }
    synchronized void observe(String accountDay,String ids,int coins,String timers,long now,boolean direct,String rows){
        if(!key.equals(accountDay)){clear();key=accountDay;}
        updateRoster(rows,now,direct);
        Set<String> found=new HashSet<>();
        if(!ids.isEmpty())found.addAll(Arrays.asList(ids.split(",")));
        // Existing Today timers cannot establish a projection for a changed roster.
        if(!found.equals(gyms)){
            current=false;previous=null;
        }
        if(!found.isEmpty())emptyConfirmed=false;

        bagRead=true;gyms=found;checkedAt=now;
        // Earned coins persist for the account-day even when the roster changes.
        if(coins<0||coins>CAP||coins<earned)return;
        earned=coins;
        if(coins==CAP){
            seconds=new long[0];current=true;earned=CAP;confirmedAt=sampledAt=now;previous=null;
            if(!timers.isEmpty()){
                String[] capped=timers.split(",");
                if(capped.length==found.size()){
                    long[] times=new long[capped.length];
                    for(int i=0;i<times.length;i++){times[i]=timer(capped[i]);if(times[i]<0)return;}
                    seconds=times;
                }
            }
            return;
        }
        String[] values=timers.isEmpty()?new String[0]:timers.split(",");
        if(values.length!=found.size()){current=false;previous=null;return;}
        long[] ages=new long[values.length];
        for(int i=0;i<values.length;i++){
            ages[i]=timer(values[i]);
            if(ages[i]<0){current=false;previous=null;return;}
        }
        Arrays.sort(ages);
        long delta=(now-previousAt)/1000;
        boolean consistent=previous!=null&&previous.length==ages.length&&previousCoins==coins&&delta>=2&&delta<=15;
        if(consistent)for(int i=0;i<ages.length;i++)
            if(Math.abs(ages[i]-previous[i]-delta)>1)consistent=false;
        if(direct)consistent=true;
        if(!consistent)current=false;
        previous=ages;previousAt=now;previousCoins=coins;
        if(consistent){current=true;seconds=ages.clone();earned=coins;confirmedAt=sampledAt=now;}
    }
    synchronized int needed(String accountDay,int goal,long now){
        return needed(accountDay,goal,now,true);
    }
    /** True only when actual earned coins today have reached the 50-coin cap (ignores expected coins). */
    synchronized boolean earnedCapReached(String accountDay){
        return !accountDay.isEmpty()&&key.equals(accountDay)&&earned>=CAP;
    }
    // Missing or stale estimates cannot establish that today's goal is covered.
    synchronized boolean coinGoalReached(String accountDay,long now){
        if(accountDay.isEmpty()||!key.equals(accountDay))return false;
        return earned==CAP||(current&&now>=checkedAt&&now-checkedAt<=90000&&now-confirmedAt<=630000
            &&projected(earned,seconds,(now-sampledAt)/1000)>=CAP);
    }
    synchronized boolean coinAllowsGym(String accountDay,long now){
        return current&&!accountDay.isEmpty()&&key.equals(accountDay)&&now>=checkedAt&&
            now-checkedAt<=90000&&now-confirmedAt<=630000&&projected(earned,seconds,(now-sampledAt)/1000)<CAP;
    }
    synchronized int needed(String accountDay,int goal,long now,boolean respectCap){
        if(!bagRead||accountDay.isEmpty()||!key.equals(accountDay)||now<checkedAt||now-checkedAt>90000)return 0;
        if(respectCap&&!coinAllowsGym(accountDay,now))return 0;
        return Math.max(0,goal-gyms.size());
    }
    // Display timers can outlive an inventory scan. Never authorize travel from them.
    synchronized int deploymentCount(String day,long now){
        if(day.isEmpty()||!key.equals(day)||!bagRead||now<checkedAt||now-checkedAt>90000)return -1;
        if(gyms.isEmpty()&&todayTimers.length>0&&now>=todayAt&&now-todayAt<=630000)return -1;
        return gyms.size();
    }
    synchronized int count(){return gyms.size();}
    synchronized String summary(String accountDay,int goal,long now){
        if(key.equals(accountDay)&&earned==CAP)return "50 / 50 earned today · Daily cap reached";
        if(!current||!key.equals(accountDay)||now-checkedAt>90000||now-confirmedAt>630000)
            return "Waiting for updated gym data · Refreshes automatically";
        int total=projected(earned,seconds,(now-sampledAt)/1000);
        int estimate=total-earned;
        return gyms.size()+(goal>0?" / "+goal:"")+" defenders · "+earned+" earned · ~"+estimate+" pending · "+total+"/50 projected"+
            (earned>=CAP?" · Daily cap reached":earned+estimate>=CAP?" · Estimate covers goal":"");
    }
}
