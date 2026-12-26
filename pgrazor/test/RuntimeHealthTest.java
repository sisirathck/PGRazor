package dev.pgrazor;
public final class RuntimeHealthTest {
    private static void check(boolean ok){if(!ok)throw new AssertionError();}
    public static void main(String[] args){
        RuntimeHealth health=new RuntimeHealth();long[] s={0,0,0,0,0,0,0};
        check(health.sample(0,true,s).contains("state=not-installed"));
        s[2]=-3;check(health.sample(5000,true,s).contains("state=faulted"));
        s[0]=1;s[2]=0;s[4]=1;
        check(health.sample(10000,true,s).contains("state=observing"));
        s[3]=1;check(health.sample(15000,true,s).contains("state=progressing"));
        check(health.sample(20000,true,s)==null);
        String legacy=health.sample(30000,true,s);
        check(legacy.contains("state=no-pulse-progress")&&!legacy.contains("enteredStage="));
        check(health.sample(35000,true,s)==null);
        s[3]=2;check(health.sample(40000,true,s).contains("state=progressing"));
        check(health.sample(45000,false,s).contains("state=background"));
        check(health.sample(145000,true,s).contains("state=observing"));
        check(health.sample(160000,true,s).contains("state=no-pulse-progress"));
        s[4]=2;check(health.sample(165000,true,s).contains("state=observing"));
        s[1]=1;check(health.sample(170000,true,s).contains("state=stopped"));
        check(health.sample(175000,true,null)==null);
        check(health.sample(180000,true,new long[3])==null);

        RuntimeHealth stages=new RuntimeHealth();
        long[] progress={1,0,0,41,1,2589,0,41,65,41,60};
        check(!stages.sample(0,true,progress).contains("enteredStage="));
        String stalled=stages.sample(15000,true,progress);
        check(stalled.contains("state=no-pulse-progress"));
        check(stalled.contains("enteredPulse=41 enteredStage=inventory completedPulse=41 completedStage=routes"));
        check(stages.sample(20000,true,progress)==null);
        check(stages.sample(75000,true,progress).contains("enteredStage=inventory"));

        progress[3]=progress[7]=progress[9]=42;
        progress[8]=progress[10]=5;
        check(stages.sample(80000,true,progress).contains("state=progressing"));
        String completed=stages.sample(95000,true,progress);
        check(completed.contains("state=no-pulse-progress"));
        check(completed.contains("enteredPulse=42 enteredStage=pulse-end completedPulse=42 completedStage=pulse-end"));
        System.out.println("PASS runtime health: legacy counters, incomplete and completed pulse, recovery and quiet cadence");
    }
}
