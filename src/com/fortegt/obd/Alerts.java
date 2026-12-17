package com.fortegt.obd;
/** User-defined advisory limits only. Three seconds persistence, reset on stale data. */
final class Alerts {
    static final int[] SIGNALS={5,15,6,7,66};
    static final String[] LABELS={"High coolant °F","High intake °F","Absolute STFT %","Absolute LTFT %","Low module V"};
    final double[] limit=new double[5];
    final long[] since=new long[5], last=new long[5];
    final boolean[] active=new boolean[5];
    String update(Telemetry t,long now){
        String warning="";
        for(int i=0;i<SIGNALS.length;i++){
            Double value=t.get(SIGNALS[i],now);
            if(value==null||limit[i]<=0){active[i]=false;since[i]=last[i]=0;continue;}
            long stamp=now-t.age(SIGNALS[i],now);
            if(stamp<last[i]||stamp-last[i]>Math.min(6000,Profiles.ttl(SIGNALS[i]))){
                active[i]=false;since[i]=0;
            }
            last[i]=stamp;
            double delta=i==4?limit[i]-value:(i==2||i==3?Math.abs(value):value)-limit[i];
            if(delta<0){since[i]=0;if(delta<(i==4?-.2:-1))active[i]=false;}
            else if(since[i]==0)since[i]=stamp;
            else if(stamp-since[i]>=3000)active[i]=true;
            if(active[i]&&warning.isEmpty())warning=LABELS[i]+"   "+Profiles.value(SIGNALS[i],value);
        }
        return warning;
    }
}