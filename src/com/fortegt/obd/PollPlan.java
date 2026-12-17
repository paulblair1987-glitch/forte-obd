package com.fortegt.obd;

/** Keep the original minimum intervals. Only prioritize when multiple
 * channels are already due. Deadlines age even under sustained overload. */
final class PollPlan {
    private final long[] due=new long[Obd.PIDS.length];
    private final boolean[] supported;
    PollPlan(boolean[] s){supported=s.clone();}
    private static int slack(int pid) {
        switch (pid) {
            case Telemetry.COOL: case Telemetry.IAT: return 3000;
            case Telemetry.BARO: return 3000;
            case Telemetry.REF: return 10000;
            case Telemetry.RPM: case Telemetry.SPEED: case Telemetry.MAP: return 0;
            default: return 100;
        }
    }
    int profile;
    int next(long now) {
        int first=-1, best=-1;
        long rank=Long.MAX_VALUE;
        for(int i=0;i<due.length;i++) {
            if(!supported[Obd.PIDS[i]]||profile==Profiles.MIN&&i>=4)continue;
            if(due[i]==0)return i; // Prime every advertised channel once in order.
            if(first<0||due[i]<due[first])first=i;
            if(due[i]>now)continue;
            long deadline=due[i]+slack(Obd.PIDS[i]);
            if(deadline<rank){best=i;rank=deadline;}
        }
        return best<0?first:best;
    }
    long due(int i){return due[i];}
    void fast(int i,long now){
        int pid=Obd.PIDS[i];
        due[i]=now+(i<3?55:Profiles.fueling(profile)&&pid==14?350:Telemetry.interval(pid));
    }
    void complete(int i,long now){due[i]=now+Telemetry.interval(Obd.PIDS[i]);}
}
