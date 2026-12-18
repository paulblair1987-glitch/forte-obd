package com.fortegt.obd;
import java.io.*;
import java.util.*;

/** One thread owns the LX. No packet from a viewer can specify a vehicle command. */
final class ScanLoop {
    interface Clock { long now(); }
    interface Log { void write(String event,String detail); }
    static final int[][] GROUP={{12,11},{13,17,98},{6,7,69},{68,35},{13,17,14}};
    static final String[] CMD={"010C0B","010D1162","01060745","014423","010D110E"};
    private final Obd obd;
    private final Obd.Adapter wire;
    private final Clock clock;
    private final Log log;
    private final PollPlan plan;
    private final boolean[] groups=new boolean[2];
    static final String BUNDLE="010C0B0D1162";
    private static final int[] FAST={12,11,13,17,98};
    boolean bundle,bundleEligible;
    private int bundleAttempts;
    private long bundleDue;
    private void publishGroup(int[] pids,Double[] values,long stamp){
        // Match the snapshot lock order. Emit log records after the whole group is visible.
        long seq;
        synchronized(stream){
            synchronized(data){
                for(int i=0;i<pids.length;i++){
                    int p=pids[i];
                    for(int j=0;j<Obd.PIDS.length;j++)if(Obd.PIDS[j]==p)plan.fast(j,stamp);
                    stream.publish(p,values[i],stamp,null,"");
                    if(values[i]!=null&&(p==12||p==11||p==13))last=stamp;
                }
                seq=stream.sequence()-pids.length;
            }
        }
        for(int i=0;i<pids.length;i++)log.write("sample",(++seq)+";"+pids[i]+";"+(values[i]==null?"NA":values[i])+";"+stamp);
    }
    Dct transmission;
    private int engineTurns;
    // Permit one bounded slow reply per already established primary group.
    // A timely reply resets the allowance. Verification stays strict.
    private final boolean[] usedLate = new boolean[3];
    private boolean primaryLatency(int group, boolean verify, long elapsed) {
        if (elapsed <= (verify && group==2 ? 155 : 500)) {
            usedLate[group]=false;
            return true;
        }
        if (verify || elapsed>650 || usedLate[group]) return false;
        usedLate[group]=true;
        return true;
    }
    private int tuneTurns;
    // ELM headers-off automatic formatting, exactly 12 payload bytes from one responder.
    static Double[] decodeBundle(String reply){
        String h=reply.toUpperCase(Locale.US).replace(" ","").trim().replaceAll("[\\r\\n]+","/");
        // LX pads only the final CAN frame. Require exactly the observed padding byte.
        if(h.matches("00C/0:[0-9A-F]{12}/1:[0-9A-F]{12}AA"))h=h.substring(0,h.length()-2);
        if(h.matches("00C/0:[0-9A-F]{12}/1:[0-9A-F]{12}"))
            h=h.substring(6,18)+h.substring(21);
        if(!h.matches("410C[0-9A-F]{4}0B[0-9A-F]{2}0D[0-9A-F]{2}11[0-9A-F]{2}62[0-9A-F]{2}"))return null;
        Double[] v=new Double[5];
        int off=4;
        for(int i=0;i<5;i++){
            byte[] d=new byte[i==0?2:1];
            for(int j=0;j<d.length;j++,off+=2)d[j]=(byte)Integer.parseInt(h.substring(off,off+2),16);
            v[i]=Obd.decode(FAST[i],d);off+=2;
        }
        return v;
    }
    private boolean bundleRead(boolean verify)throws IOException{
        long start=clock.now();
        Double[] v=decodeBundle(wire.exchange(BUNDLE,2200));
        long end=clock.now();
        if(v==null||!primaryLatency(2,verify,end-start)){
            log.write("bundle_reject",(v==null?"framing":"latency")+";"+(end-start));return false;
        }
        if(verify){
            if(!parked(end)||v[0]==null||v[0]<450||v[0]>1450||v[2]==null||v[2]!=0)return false;
            double[] tolerance={150,1.5,0,6,12};
            for(int j=0;j<FAST.length;j++){
                Double a=data.get(FAST[j],end);
                if(a==null||v[j]==null||Math.abs(v[j]-a)>tolerance[j]){
                    log.write("bundle_reject","reference;"+FAST[j]);return false;
                }
            }
        }
        if(end-start>500)log.write("group_late",BUNDLE+";"+(end-start));
        publishGroup(FAST,v,end);
        return true;
    }
    void startDct(boolean optimize)throws IOException{
        startDct(optimize,false);
    }
    void startDct(boolean optimize,boolean automatic)throws IOException{
        transmission=new Dct(wire,clock,log,data,automatic);
        // The LX short probe returned partial ISO-TP frames in all three recorded starts.
        stream.extended=true;
        transmission.poll();
        if(!optimize||transmission.disabled)return;
        for(int p:FAST)if(!support[p])return;
        bundleEligible=true;
        if(transmission.passes!=1||!idleReady(clock.now())||!groups[0]||!groups[1]){
            log.write("bundle_deferred","awaiting stopped idle and validated groups");return;
        }
        bundle=bundleRead(true);
        bundleAttempts=1;bundleDue=clock.now()+30000;
        log.write("engine_bundle",bundle?"verified":"standard groups");
        report();
    }
    private boolean refreshPrimary(long now)throws IOException{
        if(bundle){
            if(bundleRead(false))return true;
            bundle=false;bundleDue=clock.now()+30000;log.write("fallback",BUNDLE);report();
        }
        boolean rpm=data.age(12,now)>=data.age(13,now);
        int g=rpm?0:1;
        // During a Tuner DCT drive, alternate the verified speed groups so timing
        // and torque can ride on primary reads instead of taking extra turns.
        if(!rpm&&groups[1]&&Profiles.fueling(data.profile)&&timingGroup&&
                data.age(14,now)>=350&&data.age(98,now)<800){
            if(group(4,false))return true;
            timingGroup=false;timingRetry=clock.now()+30000;
            log.write("fallback",CMD[4]);
            return false;
        }
        if(groups[g]){
            if(group(g,false))return true;
            groups[g]=false;retryAt[g]=clock.now()+3000;report();
        }
        return false;
    }
    final Telemetry data;
    final DriveStream stream;
    private long last,zero=-1;
    private final Profiles.Planner extras=new Profiles.Planner();
    private final long[] retryAt=new long[2];
    private boolean retryAllowed;
    boolean fuelGroup;
    private long fuelRetry,railRetry;
    volatile boolean railGroup,timingGroup;
    private long timingRetry;
    private void checkTiming(long now)throws IOException{
        if(!retryAllowed||!groups[1]||timingGroup||now<timingRetry||!parked(now))return;
        for(int p:GROUP[4])if(!support[p]||data.get(p,now)==null||data.age(p,now)>900)return;
        timingRetry=now+30000;
        timingGroup=group(4,true);
        log.write("timing_group",timingGroup?"verified":"standard speed group");
    }
    private void checkRail(long now)throws IOException{
        if(!retryAllowed||railGroup||now<railRetry||!parked(now))return;
        for(int p:GROUP[3])if(extras.cooldown[Profiles.index(p)]>now)return;
        for(int p:GROUP[3])if(!support[p]||data.get(p,now)==null||data.age(p,now)>1800)return;
        railRetry=now+30000;
        railGroup=group(3,true);
        log.write("rail_group",railGroup?"verified":"single reads");
    }
    private void checkFuel(long now)throws IOException{
        if(!retryAllowed||fuelGroup||now<fuelRetry||!parked(now)||!support[6]||!support[7]||!support[69])return;
        for(int p:GROUP[2])if(data.get(p,now)==null||extras.cooldown[Profiles.index(p)]>now)return;
        fuelRetry=now+30000;
        fuelGroup=group(2,true);
        log.write("fuel_group",fuelGroup?"verified":"single reads");
    }
    volatile int custom=15;
    volatile String readiness="";
    private final boolean[] support;
    private final int[] invalid=new int[256];
    private final int[] missingLambda=new int[256];
    private long unavailable(int pid,String cmd,long at){
        int streak=++missingLambda[pid];
        if(streak==1||streak%8==0)log.write("lambda_unavailable",cmd+";"+streak);
        // Do not let intermittent sentinel words erase real transport failures.
        // Give brief gaps normal cadence. Back off sustained gaps independently.
        if(streak>=8){
            long pause=at+Math.min(5000,1000L*(1+(streak-8)/2));
            extras.cooldown[Profiles.index(pid)]=pause;
            return pause;
        }
        return at+Profiles.cadence(data.profile,pid,custom);
    }
    private static String fuelGap(byte[] payload,String reply){
        if(payload!=null && payload.length>=2){
            int word=((payload[0]&255)<<8)|(payload[1]&255);
            if(word==0)return "endpoint_0000";
            if(word==65535)return "endpoint_FFFF";
        }
        return "NO DATA".equalsIgnoreCase(reply.trim())?"no_data":"invalid_reply";
    }
    private void extra(int i)throws IOException{
        int p=Profiles.EXTRA[i];
        if(!obd.supports(p))throw new IOException("Unadvertised channel");
        String cmd=String.format(Locale.US,"01%02X",p);
        String reply=wire.exchange(cmd,2200);
        long time=clock.now();
        Double value;
        if(p==1){
            Obd.Monitor result=Obd.monitor(reply);
            readiness=result.readiness;
            value=result.status;
            log.write("readiness",readiness);
        }else {
            byte[] payload=Obd.payload(reply,p,Profiles.length(p));
            value=Profiles.decode(p,payload);
            if(Profiles.fuelChannel(p)&&value==null)
                log.write("fuel_gap",p+";"+fuelGap(payload,reply));
            if((p==52||p==68)&&Profiles.excursion(value))log.write("lambda_review",p+";"+value);
            // A well-formed lambda sentinel is a transient missing sample.
            // Keep the long cooldown for real failures (NO DATA, malformed, conflict).
            if((p==52||p==68)&&payload!=null&&value==null){
                publish(p,null,time);
                extras.due[i]=unavailable(p,cmd,time);
                return;
            }
        }
        publish(p,value,time);
        invalid[p]=value==null?invalid[p]+1:0;
        if(value!=null)missingLambda[p]=0;
        extras.due[i]=time+(data.profile==Profiles.FUEL&&p==52&&railGroup&&(transmission==null||transmission.disabled)?175:Profiles.cadence(data.profile,p,custom));
        if(invalid[p]>=2)extras.cooldown[i]=time+30000;
    }
    void select(int profile){
        if(!Profiles.valid(profile))return;
        if(data.profile!=profile){
            if(railGroup)railRetry=0;
            railGroup=false;
            extras.reset();
            tuneTurns=0;
        }
        plan.profile=data.profile=profile;
        log.write("profile",Profiles.LABEL[profile]+";mask="+custom);
    }
    volatile String mode="Single";
    ScanLoop(Obd.Adapter wire,Clock clock,Log log,Obd.Stage status,Telemetry t,String id)throws IOException{
        this.clock=clock;this.log=log;this.wire=wire;
        obd=new Obd(wire,(c,r)->{},status);
        data=t;
        data.liveMode();
        data.configure(obd.supported(),obd.bitmapReport());
        support=obd.supported();plan=new PollPlan(support);
        stream=new DriveStream(id,data);
        last=clock.now();
    }
    static Double[] decode(int g,String raw){
        return decode(g,raw,false);
    }
    static Double[] decode(int g,String raw,boolean verifiedRail){
        return decode(g,raw,verifiedRail,null);
    }
    private static Double[] decode(int g,String raw,boolean verifiedRail,String[] missingReasons){
        String answer=null;
        for(String line:raw.toUpperCase(Locale.US).split("[\\r\\n]+")){
            String r=line.replace(" ","").trim();
            if(r.isEmpty()||r.equals(CMD[g]))continue;
            if(!r.matches("41[0-9A-F]+")||r.length()!=(g==0?12:14)||answer!=null&&!answer.equals(r))return null;
            answer=r;
        }
        if(answer==null)return null;
        Double[] out=new Double[GROUP[g].length];
        int pos=2,i=0;
        for(int p:GROUP[g]){
            if(Integer.parseInt(answer.substring(pos,pos+2),16)!=p)return null;
            pos+=2;
            byte[] d=new byte[g==2||g==3?Profiles.length(p):(p==12?2:1)];
            for(int k=0;k<d.length;k++,pos+=2)d[k]=(byte)Integer.parseInt(answer.substring(pos,pos+2),16);
            Double v=g==2||g==3?Profiles.decode(p,d):Obd.decode(p,d);
            // A verified 44/23 pair may preserve a valid channel independently.
            // All framing, PID order and responder checks still apply.
            if(v==null&&!(verifiedRail&&g==3&&(p==68||p==35)))return null;
            if(v==null&&missingReasons!=null)missingReasons[i]=fuelGap(d,"");
            out[i++]=v;
        }
        return out;
    }
    private void publish(int pid,Double v,long at){
        for(int i=0;i<Obd.PIDS.length;i++)if(Obd.PIDS[i]==pid)plan.fast(i,at);
        stream.publish(pid,v,at,obd.gearStatus(),obd.gearRaw());
        if(v!=null&&(pid==12||pid==13||pid==11))last=at;
        log.write("sample",stream.sequence()+";"+pid+";"+(v==null?"NA":v)+";"+at);
    }
    private void single(int p)throws IOException{
        Double v=obd.read(p);
        publish(p,v,clock.now());
    }
    private boolean group(int g,boolean check)throws IOException{
        for(int p:GROUP[g])if(!obd.supports(p))return false;
        long before=clock.now();
        String[] missingReasons=g==3?new String[GROUP[g].length]:null;
        Double[] values=decode(g,wire.exchange(CMD[g],2200),g==3&&!check&&railGroup,missingReasons);
        long now=clock.now();
        if(values==null||(g<2?!primaryLatency(g,check,now-before):now-before>500))return false;
        if(now-before>500)log.write("group_late",CMD[g]+";"+(now-before));
        if(check) {
            if(!parked(now))return false;
            for(int i=0;i<values.length;i++){
                int pid=GROUP[g][i];Double v=data.get(pid,now);
                if(v==null||Math.abs(v-values[i])>(pid==12?150:pid==13?0:pid==11?1.5:pid==14?5:pid==68?0.05:pid==35?Math.max(30,v*0.12):10))return false;
            }
        }
        if(g==2||g==3){
            for(int k=0;k<values.length;k++){
                int pid=GROUP[g][k];
                if(values[k]!=null){invalid[pid]=0;missingLambda[pid]=0;extras.cooldown[Profiles.index(pid)]=0;}
                else {
                    // A good paired reply may include a missing endpoint. Record the
                    // gap per PID and keep polling the pair for the other channel.
                    int streak=++missingLambda[pid];
                    log.write("fuel_gap",pid+";"+missingReasons[k]);
                    if(streak==1||streak%8==0)log.write("lambda_unavailable",CMD[g]+";"+streak);
                }
                if(pid==68&&Profiles.excursion(values[k]))log.write("lambda_review",pid+";"+values[k]);
            }
        }
        publishGroup(GROUP[g],values,now);
        return true;
    }
    private boolean idleReady(long now){
        Double rpm=data.get(12,now);
        return parked(now)&&rpm!=null&&rpm>=450&&rpm<=1450&&data.age(12,now)<500&&data.age(13,now)<500;
    }
    private boolean parked(long at) {
        Double v=data.get(13,at),rpm=data.get(12,at);
        return v!=null&&v==0&&rpm!=null&&rpm>0&&rpm<1500;
    }
    void prime(boolean test)throws IOException {
        retryAllowed=test;for(int p:new int[]{13,12,11,51})if(obd.supports(p))single(p);
        if(test&&parked(clock.now())){
            for(int g=0;g<2;g++){
                if(g==1)for(int p:GROUP[g])if(obd.supports(p))single(p);
                if(parked(clock.now()))groups[g]=group(g,true);
            }
        }
        for(int g=0;g<2;g++)retryAt[g]=clock.now()+3000;
        report();
    }
    private void report(){
        mode=bundle?"5 PID":groups[0]?(groups[1]?"Grouped":"RPM + MAP"):(groups[1]?"Speed group":"Single");
        log.write("mode",mode);
    }
    long step()throws IOException{
        long wait=engineStep();
        if(transmission!=null)transmission.poll();
        return wait;
    }
    private int emergencyTurns;
    private long engineStep()throws IOException{
        long now=clock.now();
        if(now-last>12000)throw new IOException("No fresh engine data");
        Double rpm=data.get(12,now),speed=data.get(13,now);
        if(rpm!=null&&rpm==0&&speed!=null&&speed==0){
            if(zero<0)zero=now;
            if(now-zero>=90000)throw new IOException("Engine stopped");
        }else zero=-1;
        int change=data.requested.getAndSet(-1);
        if(Profiles.valid(change)){
            if(speed!=null&&speed==0)select(change);else log.write("profile_rejected","speed");
        }
        if(retryAllowed&&parked(now)){
            for(int g=0;g<2;g++)if(!groups[g]&&now>=retryAt[g]){
                retryAt[g]=now+10000;
                boolean ok=true;
                for(int p:GROUP[g])if(!support[p])ok=false;
                if(!ok){retryAt[g]=Long.MAX_VALUE;continue;}
                single(13);
                if(!parked(clock.now()))return 0;
                for(int p:GROUP[g])if(p!=13)single(p);
                if(parked(clock.now())&&group(g,true)){
                    groups[g]=true;log.write("recovered",CMD[g]);report();
                }
                return 0;
            }
        }
        boolean active=transmission!=null&&!transmission.disabled;
        if(active&&!bundle&&bundleEligible&&bundleAttempts<3&&now>=bundleDue&&
           groups[0]&&groups[1]&&transmission.passes==3&&idleReady(now)&&data.age(13,now)<300){
            bundleAttempts++;bundleDue=now+30000;
            bundle=bundleRead(true);
            log.write("bundle_retry",bundle?"verified":"standard groups");report();return 0;
        }
        // Reserve overdue primary turns, but guarantee normal work on every third turn.
        if(!active&&Profiles.fueling(data.profile)&&groups[0]&&groups[1]&&emergencyTurns<2
            &&Math.max(data.age(12,now),data.age(13,now))>=320){
            emergencyTurns++;
            if(refreshPrimary(now))return 0;
            now=clock.now();
        }
        emergencyTurns=0;
        if(active&&groups[0]&&groups[1]){
            // Bound extra work even in Research. Reserve regular turns for other deadlines, even with DCT active.
            int stride=data.profile==Profiles.PERF||data.profile==Profiles.MIN?5:Profiles.fueling(data.profile)?(bundle?2:3):3;
            if(++engineTurns%stride!=0 && (data.age(12,now)>=70||data.age(13,now)>=70)){
                if(refreshPrimary(now))return 0;
                now=clock.now();
            }
        }
        if(Profiles.fueling(data.profile)){
            if(data.profile==Profiles.TUNE)checkFuel(now);
            checkRail(clock.now());
            checkTiming(clock.now());
            now=clock.now();
        }
        // Most active DCT turns already went to primary data. If timing is
        // covered there, spend two of three remaining turns on tuning data.
        boolean tuneShare=active&&groups[0]&&groups[1]&&!bundle&&timingGroup&&Profiles.fueling(data.profile);
        extras.fastFuel=fuelGroup&&!(active&&groups[0]&&groups[1]);
        int extra;
        if(tuneShare){
            extra=++tuneTurns%3==0?-1:extras.dueNow(now,data.profile,custom,support);
        }else{
            extra=extras.next(now,data.profile,custom,support,groups[0]&&groups[1]);
        }
        // Under sustained delay, reserve a turn for the primary measurements.
        if(extra>=0&&Profiles.fueling(data.profile)&&(data.age(12,now)>800||data.age(13,now)>800)){
            if(groups[0]&&groups[1]&&refreshPrimary(now))return 0;
            extra=-1;
        }
        if(extra>=0){
            int p=Profiles.EXTRA[extra];
            if(railGroup&&Profiles.fueling(data.profile)&&(p==68||p==35)&&extras.cooldown[Profiles.index(68)]<=now){
                if(group(3,false)){
                    for(int pid:GROUP[3])extras.due[Profiles.index(pid)]=clock.now()+(data.profile==Profiles.FUEL?(active?230:175):320);
                    return 0;
                }
                railGroup=false;railRetry=clock.now()+30000;
                log.write("fallback",CMD[3]);
            }
            if(fuelGroup&&data.profile==Profiles.TUNE&&(p==6||p==7||p==69)){
                if(group(2,false)){
                    for(int pid:GROUP[2])extras.due[Profiles.index(pid)]=clock.now()+400;
                    return 0;
                }
                fuelGroup=false;fuelRetry=clock.now()+30000;
                log.write("fallback",CMD[2]);
            }
            extra(extra);return 0;
        }
        int i=plan.next(now);
        if(i<0)throw new IOException("No advertised channels");
        if(plan.due(i)>now)return Math.min(50,plan.due(i)-now);
        int p=Obd.PIDS[i];
        if(bundle&&(p==12||p==11||p==13||p==17||p==98)&&refreshPrimary(now))return 0;
        boolean timing=Profiles.fueling(data.profile)&&groups[1]&&timingGroup;
        // Piggyback torque before its deadline instead of making a separate 0162 turn.
        if(data.profile==Profiles.FUEL&&timing&&(p==13||p==17||p==98)&&data.age(98,now)>=550&&data.age(14,now)<450){
            if(group(1,false))return 0;
            groups[1]=false;retryAt[1]=clock.now()+3000;report();single(p);return 0;
        }
        if(timing&&(p==13||p==17||p==14)){
            if(group(4,false))return 0;
            timingGroup=false;timingRetry=clock.now()+30000;
            log.write("fallback",CMD[4]);
            single(p);return 0;
        }
        for(int g=0;g<2;g++)if(groups[g]&&!(g==1&&timing))for(int q:GROUP[g])if(p==q){
            if(group(g,false))return 0;
            groups[g]=false;retryAt[g]=clock.now()+3000;
            log.write("fallback",CMD[g]); report();
        }
        single(p);
        return 0;
    }
}

