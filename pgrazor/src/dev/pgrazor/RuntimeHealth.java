package dev.pgrazor;

/** Read-only scheduler progress classification. No hook repair or gameplay decisions. */
final class RuntimeHealth {
    private long lastPulses=-1, lastGeneration=-1, progressAt, reportedAt, lastAgeMs=-1;
    private boolean wasForeground, observedProgress;
    private String lastState="";

    String state() { return lastState; }
    long pulseAgeMs() { return lastAgeMs; }

    // Native snapshot: installed, stopping, fault, pulses, generation, ownerTid, readyMask,
    // optionally followed by enteredPulse, enteredStage, completedPulse, completedStage.
    String sample(long nowMs, boolean foreground, long[] nativeState) {
        if(nativeState==null||nativeState.length<7)return null;
        long pulses=nativeState[3], generation=nativeState[4];
        boolean reset=lastPulses<0||generation!=lastGeneration||(!wasForeground&&foreground);
        if(reset){progressAt=nowMs;observedProgress=false;}
        else if(pulses!=lastPulses){progressAt=nowMs;observedProgress=true;}
        lastPulses=pulses;lastGeneration=generation;wasForeground=foreground;
        long age=Math.max(0,nowMs-progressAt);
        lastAgeMs=age;
        String state=nativeState[2]!=0?"faulted":nativeState[1]!=0?"stopped":nativeState[0]==0?"not-installed"
            :!foreground?"background":age>=15000?"no-pulse-progress":observedProgress?"progressing":"observing";
        if(state.equals(lastState)&&nowMs-reportedAt<60000)return null;
        lastState=state;reportedAt=nowMs;
        String stages="";
        if(state.equals("no-pulse-progress")&&nativeState.length>=11){
            stages=" enteredPulse="+nativeState[7]+" enteredStage="+stageName(nativeState[8])
                +" completedPulse="+nativeState[9]+" completedStage="+stageName(nativeState[10]);
        }
        return "state="+state+" installed="+nativeState[0]+" stopping="+nativeState[1]+" fault="+nativeState[2]
            +" pulses="+pulses+" pulseProgressAgeMs="+age+" generation="+generation
            +" ownerTid="+nativeState[5]+" readyMask="+nativeState[6]+" foregroundGate="+foreground+stages
            +"; no-pulse-progress alone does not prove a detached hook";
    }

    // The runtime host uses feature IDs for the per-host stages.
    private static String stageName(long stage) {
        if(stage>=60&&stage<=69)return HOST_STAGES[(int)stage-60];
        if(stage==58)return "catch-wait";
        if(stage==71)return "spawn";
        if(stage>=0&&stage<PULSE_STAGES.length)return PULSE_STAGES[(int)stage];
        return "unknown-"+stage;
    }

    private static final String[] PULSE_STAGES={"none","setup","collector","hook-report","perf-flush","pulse-end"};
    private static final String[] HOST_STAGES={"routes","shared","quick-ball","encounter","camera","inventory",
        "combat","spin","account","interaction"};
}
