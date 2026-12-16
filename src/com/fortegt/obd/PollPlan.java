package com.fortegt.obd;
final class PollPlan {
    private final long[] due=new long[Obd.PIDS.length];
    private final boolean[] supported;
    PollPlan(boolean[] s){supported=s.clone();}
    int next(){int n=-1;for(int i=0;i<due.length;i++)if(supported[Obd.PIDS[i]]&&(n<0||due[i]<due[n]))n=i;return n;}
    long due(int i){return due[i];}
    void complete(int i,long now){due[i]=now+Telemetry.interval(Obd.PIDS[i]);}
}
