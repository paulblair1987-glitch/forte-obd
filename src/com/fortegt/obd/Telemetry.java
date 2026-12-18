package com.fortegt.obd;

import java.util.ArrayDeque;
import java.util.Locale;

/** Monotonic timestamps; all mutation/access synchronized for UI and polling threads. */
final class Telemetry {
    static final int RPM=0x0C,SPEED=0x0D,MAP=0x0B,BARO=0x33,COOL=5,IAT=15,THROTTLE=17,TIMING=14,TORQUE=0x62,REF=0x63,GEAR=0xA4;
    static final double[] RATIOS={3.643,2.174,1.826,1.024,.809,.854,.717};
    static final double[] FINAL={4.643,4.643,3.611,4.643,4.643,3.611,3.611};
    static final double MILES_PER_WHEEL_REV=Math.PI*(18*25.4+2*225*.40)/1609344.0;
    static final double DEFAULT_WEIGHT=3380; // provisional 3080 lb car + 300 lb occupant/cargo
    private final Double[] values=new Double[256];
    private final long[] times=new long[256], first=new long[256], last=new long[256];
    private final int[] counts=new int[256];
    private final long[][] recent=new long[256][];
    synchronized double recentHz(int p,long now){
        long[] a=recent[p];if(a==null)return 0;
        long min=now,max=0;int n=0;
        for(long at:a)if(at>0&&now>=at&&now-at<=8000){min=Math.min(min,at);max=Math.max(max,at);n++;}
        return n>1&&max>min?(n-1)*1000.0/(max-min):0;
    }
    private boolean[] support=new boolean[256];
    private boolean scanned,offline,strict;
    volatile Dct.Sample dct;
    private final long[] dctTimes=new long[48];
    private int dctCount;
    synchronized void acceptDct(Dct.Sample s){
        if(s!=null)dctTimes[dctCount++%dctTimes.length]=s.time;
        dct=s;
    }
    synchronized String dctRate(long now){
        if(transmission(now)==null)return "—";
        int n=0;long min=now,max=0;
        for(long at:dctTimes)if(at>0&&at<=now&&now-at<=8000){
            n++;min=Math.min(min,at);max=Math.max(max,at);
        }
        return n>1&&max>min?String.format(Locale.US,"%.1f Hz",(n-1)*1000.0/(max-min)):"…";
    }
    volatile String dctState="";
    Dct.Sample transmission(long now){
        Dct.Sample s=dct;
        return s!=null&&now>=s.time&&now-s.time<=Dct.TTL?s:null;
    }
    volatile String driveId="";
    volatile int profile=0,ratio=1470;
    volatile boolean showAfr=true;
    volatile int[] layout;
    final java.util.concurrent.atomic.AtomicInteger requested=new java.util.concurrent.atomic.AtomicInteger(-1);
    private final Double[] peak=new Double[256];
    private final Double[] low=new Double[256];
    private Double topBoost,bottomBoost;
    synchronized Double minimum(int pid){return pid==0?bottomBoost:low[pid];}
    synchronized Double peak(int pid){return pid==0?topBoost:peak[pid];}
    synchronized void resetPeaks(){java.util.Arrays.fill(peak,null);java.util.Arrays.fill(low,null);bottomBoost=topBoost=null;}
    private String timing="";
    synchronized void liveMode(){ strict=true; }
    synchronized void timing(String detail){timing=detail;}
    synchronized String timing(){return timing;}
    private Integer actualGear; private long actualGearTime;
    synchronized void putGearStatus(Integer g,long now){actualGear=g;actualGearTime=now;}
    private String gearRaw="";
    synchronized void putGear(Double ratio,Integer status,String raw,long now){
        put(GEAR,ratio,now);
        putGearStatus(status,now);
        gearRaw=raw;
    }
    synchronized long statusAge(long now){return actualGear(now)==null?-1:now-actualGearTime;}
    synchronized Integer reportedGear(long now){
        Dct.Sample s=transmission(now);
        if(s!=null)return s.current;
        Integer a=actualGear(now);
        return a!=null&&a>=1&&a<=7?a:null;
    }
    synchronized long gearAge(long now){Dct.Sample s=transmission(now);if(s!=null)return now-s.time;return actualGear(now)==null?-1:now-actualGearTime;}
    synchronized String rawGear(long now){return now>=actualGearTime&&now-actualGearTime<=ttl(GEAR)?gearRaw:"";}
    synchronized Integer actualGear(long now){return actualGear!=null&&now>=actualGearTime&&now-actualGearTime<=ttl(GEAR)?actualGear:null;}
    synchronized Telemetry offlineCopy(){Telemetry t=new Telemetry();t.weight=weight;t.scanned=scanned;t.offline=true;t.bitmap=bitmap;t.support=support.clone();System.arraycopy(counts,0,t.counts,0,256);System.arraycopy(times,0,t.times,0,256);System.arraycopy(first,0,t.first,0,256);System.arraycopy(last,0,t.last,0,256);return t;}
    private String bitmap="Not scanned";
    private final ArrayDeque<double[]> speeds=new ArrayDeque<>();
    private int candidate=0, stable=0;
    private long candidateSince, lastPair=-1;
    private double previousRatio=0;
    private String gearLabel="Unavailable";
    private double weight=DEFAULT_WEIGHT;
    synchronized void configure(boolean[] s,String report){support=s.clone();scanned=true;bitmap=report;}
    synchronized void weight(double w){if(w>=2000&&w<=6000)weight=w;}
    synchronized double weight(){return weight;}
    synchronized String bitmap(){return bitmap;}
    synchronized boolean supports(int pid){return support[pid];}
    synchronized boolean scanned(){return scanned;}
    static long interval(int pid){switch(pid){case RPM:case SPEED:case MAP:return 180;case THROTTLE:case TIMING:case TORQUE:case GEAR:return 800;case REF:return 15000;case BARO:return 5000;default:return 3000;}}
    static long ttl(int pid){switch(pid){case RPM:case SPEED:case MAP:return 1500;case THROTTLE:case TIMING:case TORQUE:case GEAR:return 2200;case BARO:return 12000;case REF:return 35000;default:return 9000;}}
    private final String[] reasons=new String[256];
    synchronized void reason(int pid,String why){reasons[pid]=why;}
    synchronized String relayLabel(long now){
        if(transmission(now)!=null && "TCM live".equals(dctState))return "Phone DCT";
        if(dctState.startsWith("Engine only"))return "Engine only";
        if(dctState.startsWith("Check Park"))return "Check Park";
        if(Dct.READY.equals(dctState))return "TCM ready";
        if("TCM live".equals(dctState))return "TCM stale";
        return dctState.isEmpty()?"Phone • Engine":"TCM checking";
    }
    synchronized boolean lowMapMotion(long now){
        Double m=get(MAP,now),s=get(SPEED,now);
        return m!=null&&s!=null&&s>0&&m<7&&age(MAP,now)<=800&&age(SPEED,now)<=800;
    }
    synchronized String fuelState(int p,long now){
        if(!scanned||!support[p]||offline)return state(p,now);
        Double v=get(p,now);
        if(v==null){
            if(values[p]!=null)return "Expired";
            if((p==52||p==68)&&"ECU unavailable".equals(reasons[p])&&lowMapMotion(now))
                return "No reading · low MAP";
            return reasons[p]!=null?reasons[p]:"Waiting";
        }
        return ((p==52||p==68)&&Profiles.excursion(v)?"Review  ":"")+
            ("Held".equals(reasons[p])?"Held  ":"")+age(p,now)+" ms";
    }
    synchronized void put(int pid,Double value,long now){
        if(!support[pid])return;
        reasons[pid]=value==null?"ECU unavailable":null;
        values[pid]=value; if(value==null){if(pid==SPEED)speeds.clear();return;}
        times[pid]=now;
        if(recent[pid]==null)recent[pid]=new long[96];recent[pid][counts[pid]%96]=now;
        if(low[pid]==null||value<low[pid])low[pid]=value;
        if(peak[pid]==null||value>peak[pid])peak[pid]=value;
        if(pid==MAP||pid==BARO){
            Double b=boost(now);
            if(b!=null){
                if(bottomBoost==null||b<bottomBoost)bottomBoost=b;
                if(topBoost==null||b>topBoost)topBoost=b;
            }
        }
        if(counts[pid]++==0)first[pid]=now; last[pid]=now;
        if(pid==SPEED){speeds.add(new double[]{now,value});while(!speeds.isEmpty()&&now-speeds.peek()[0]>3500)speeds.remove();}
    }
    synchronized Double get(int pid,long now){return support[pid]&&values[pid]!=null&&now>=times[pid]&&now-times[pid]<=Profiles.ttl(pid)?values[pid]:null;}
    synchronized long age(int pid,long now){return counts[pid]==0?-1:Math.max(0,now-times[pid]);}
    synchronized int count(int pid){return counts[pid];}
    synchronized double hz(int pid){return counts[pid]>1&&last[pid]>first[pid]?(counts[pid]-1)*1000.0/(last[pid]-first[pid]):0;}
    synchronized String state(int pid,long now){return !scanned?"Not scanned":!support[pid]?"Not advertised":offline?"Disconnected":get(pid,now)!=null?"Fresh":counts[pid]==0?"No valid reply":values[pid]==null?"No data":"Stale";}
    synchronized Double boost(long now){Double m=get(MAP,now),b=get(BARO,now);return m==null||b==null||b<=0?null:m-b;}
    synchronized Double engineHp(long now){Double r=get(RPM,now),p=get(TORQUE,now),ref=get(REF,now);return r==null||p==null||ref==null||ref<=0||p<=0||r<=0||Math.abs(times[RPM]-times[TORQUE])>(strict?250:1000)||strict&&(now-times[RPM]>600||now-times[TORQUE]>600)?null:p/100*ref*r/7120.909;}
    static int match(double value,double[] options,double tolerance){int best=0;double error=100,second=100;for(int i=0;i<options.length;i++){double e=Math.abs(value/options[i]-1);if(e<error){second=error;error=e;best=i+1;}else if(e<second)second=e;}return error<=tolerance&&second-error>.025?best:0;}
    static double rpmPerMph(int gear){return RATIOS[gear-1]*FINAL[gear-1]/(60*MILES_PER_WHEEL_REV);}
    synchronized Integer gear(long now){
        Dct.Sample s=transmission(now);
        if(s!=null){
            gearLabel="TCM";
            return s.current>=1&&s.current<=7?s.current:null;
        }
        Double r=get(RPM,now),v=get(SPEED,now); gearLabel="Unavailable";
        if(strict){Integer direct=actualGear(now);if(direct!=null&&direct>=1&&direct<=7){gearLabel="ECU reported";return direct;}return null;}
        if(r==null||v==null||v<8||r<900||Math.abs(times[RPM]-times[SPEED])>650){resetGear();return null;}
        double ratio=r/v; double[] options=new double[7];for(int i=0;i<7;i++)options[i]=rpmPerMph(i+1);
        int est=match(ratio,options,.075); Double actual=get(GEAR,now); Integer direct=actualGear(now);int reported=0;
        if(actual!=null&&actual>0){reported=match(actual,RATIOS,.025);if(reported==0||reported!=est){resetGear();return null;}}
        if(direct!=null&&(direct<1||direct>7||direct!=est)){resetGear();return null;}
        // Unsigned vehicle speed cannot separate reverse from first when the overall ratios are nearly identical.
        if(est==0||(est==1&&reported!=1)){resetGear();return null;}
        long pair=Math.min(times[RPM],times[SPEED]);
        if(candidate!=est||previousRatio<=0||Math.abs(ratio/previousRatio-1)>.055){candidate=est;stable=1;candidateSince=pair;lastPair=pair;previousRatio=ratio;return null;}
        if(pair!=lastPair){lastPair=pair;stable++;previousRatio=ratio;}
        if(stable<3||pair-candidateSince<600)return null;
        gearLabel=direct!=null?"ECU reported":reported>0?"ECU ratio matched":"Estimated";return est;
    }
    private void resetGear(){candidate=stable=0;previousRatio=0;lastPair=-1;}
    synchronized String gearLabel(){return gearLabel;}
    synchronized Double wheelHp(long now){
        Double v=get(SPEED,now); if(v==null||v<15||speeds.size()<4)return null;
        double[] a=speeds.peek(),b=speeds.peekLast();double dt=(b[0]-a[0])/1000;
        if(dt<1.5||dt>3.5||now-b[0]>1000||b[1]-a[1]<3)return null;
        double meanT=0,meanV=0;for(double[] s:speeds){meanT+=(s[0]-a[0])/1000;meanV+=s[1]*.44704;}meanT/=speeds.size();meanV/=speeds.size();double cov=0,var=0,prev=a[0];for(double[] s:speeds){if(s[0]-prev>1200)return null;prev=s[0];double t=(s[0]-a[0])/1000-meanT;cov+=t*(s[1]*.44704-meanV);var+=t*t;}
        double accel=cov/var;if(accel<.3||accel>8)return null;double ms=meanV,m=weight*.45359237;return (m*accel+m*9.80665*.012+.5*1.225*.68*ms*ms)*ms/745.699872;
    }
    synchronized String freshInputs(long now) {
        StringBuilder names = new StringBuilder();
        int n = 0;
        int[] ids = {RPM, SPEED, MAP, BARO};
        String[] labels = {"RPM", "Speed", "MAP", "BARO"};
        for (int i = 0; i < ids.length; i++) if (get(ids[i], now) != null) {
            names.append("  ").append(labels[i]);
            n++;
        }
        return n + "/4" + names;
    }
    synchronized String summary(long now){StringBuilder s=new StringBuilder();for(int p:Profiles.ALL){if(Profiles.index(p)>=0&&count(p)==0&&!supports(p))continue;Double v=get(p,now);s.append(String.format(Locale.US,"%02X  %-20s %s | %s | %s | %.2f Hz (%d)\n",p,Profiles.name(p),v==null?"-":String.format(Locale.US,"%.2f",v),state(p,now),age(p,now)<0?"-":age(p,now)+" ms",hz(p),count(p)));}return s.toString();}
    static Telemetry demo(long now){Telemetry t=new Telemetry();boolean[] b=new boolean[256];for(int p:Obd.PIDS)b[p]=true;b[GEAR]=false;t.configure(b,"SIMULATED");for(int i=4;i>=0;i--){long time=now-i*550;double speed=62-i*2; t.put(SPEED,speed,time);t.put(RPM,speed*rpmPerMph(3),time);t.put(MAP,25.9,time);t.put(BARO,14.4,time);t.put(COOL,194.0,time);t.put(IAT,92.0,time);t.put(THROTTLE,73.0,time);t.put(TIMING,12.0,time);t.put(TORQUE,87.0,time);t.put(REF,300.0,time);t.gear(time);}return t;}
}
