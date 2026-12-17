package com.fortegt.obd;
import java.util.*;

/** Inject the owner's transient lambda replies into the existing timing simulator. */
public final class N75Check {
    static final class Trace extends RateCheck.Sim {
        int measured, paired, missing, singles;
        long second, recovery, target;
        boolean armed, reject, cooldown;
        Trace()throws Exception {super(false,false);}
        @Override public String exchange(String c,int timeout){
            String value=super.exchange(c,timeout);
            if(!armed)return value;
            if(c.equals("0134")){
                measured++;
                if(cooldown)return "NO DATA";
                if(measured==1)return "4134FFFF83AD";
                if(measured==2){second=now;return "4134FFFF83B7";}
                if(measured==3)recovery=now;
                return "41346A4F7EB0";
            }
            if(c.equals("014423")){
                paired++;
                if(reject)return "41448000230189\r41448000230190";
                if(measured>0&&missing<2){missing++;target=now;return "4144FFFF23022C";}
            }
            if(c.equals("0144"))singles++;
            return value;
        }
    }
    static void run(boolean dct,boolean baseline)throws Exception {
        Trace s=new Trace();
        Telemetry t=new Telemetry();
        ScanLoop loop=new ScanLoop(s,()->s.now,s::log,msg->{},t,"n75");
        loop.select(Profiles.TUNE);loop.prime(true);
        if(dct)loop.startDct(true);
        long end=s.now+18000;
        while(s.now<end)tick(loop,s);
        assert loop.railGroup&&loop.fuelGroup;
        s.armed=true;
        long begin=s.now;
        int rail=t.count(35), rpm=t.count(12), pairs=0,missing=0, measured=0;
        boolean partial=true,blank=true;
        while(s.now<begin+35000){
            tick(loop,s);
            if(s.measured!=measured){
                measured=s.measured;
                if(measured<=2)blank&=t.get(52,s.now)==null;
                if(measured==3)assert t.get(52,s.now)!=null;
            }
            boolean newPair=s.missing!=missing;
            if(newPair){
                missing=s.missing;
                partial&=t.get(68,s.now)==null&&t.get(35,s.now)!=null&&
                    Math.abs(t.get(35,s.now)-5560*Obd.PSI_PER_KPA)<.001&&t.age(35,s.now)==s.now-s.target;
            }
            pairs=s.paired;
            if(!baseline&&newPair){
                DriveStream rx=new DriveStream("n75",new Telemetry());
                rx.data.configure(support(t),t.bitmap());
                rx.apply(new DriveStream.Frame(AlphaCheck.input(loop.stream.snapshot(s.now,1)),1,dct),s.now+50,50,s::log);
                assert rx.data.get(68,s.now+50)==null&&rx.data.get(35,s.now+50)!=null;
            }
        }
        double seconds=(s.now-begin)/1000.;
        System.out.printf(Locale.US,"SIM N75 %s after sentinel: next measured request %d ms, measured requests %d, paired requests %d, rail %.2f Hz, RPM %.2f Hz, kept valid rail %b%n",
            dct?"DCT":"engine",s.recovery-s.second,s.measured,pairs,(t.count(35)-rail)/seconds,(t.count(12)-rpm)/seconds,partial);
        if(baseline){
            assert blank&&!partial&&s.recovery-s.second>=30000;
            return;
        }
        assert blank&&partial&&missing==2&&loop.railGroup&&s.singles==0;
        assert s.second>0&&s.recovery>s.second&&s.recovery-s.second<2600&&s.measured>=25;
        assert t.count(35)-rail==pairs&&t.get(68,s.now)!=null;
        s.reject=true;s.cooldown=true;s.measured=0;
        end=s.now+12000;
        while(s.now<end)tick(loop,s);
        assert !loop.railGroup&&s.singles>0&&s.measured==2&&t.get(52,s.now)==null;
        s.reject=false;s.cooldown=false;
        end=s.now+42000;
        while(s.now<end)tick(loop,s);
        assert loop.railGroup&&s.measured>2&&t.get(52,s.now)!=null;
    }
    static boolean[] support(Telemetry data){
        boolean[] supported=new boolean[256];
        for(int pid:Profiles.ALL)supported[pid]=data.supports(pid);
        return supported;
    }
    static void tick(ScanLoop l,Trace s)throws Exception{
        long wait=l.step();s.now+=wait;
    }
    public static void main(String[] args)throws Exception{
        boolean baseline=args.length==1&&args[0].equals("baseline");
        run(true,baseline);run(false,baseline);
        if(baseline)return;
        System.out.println("PASS N75 sentinel, partial pair, conflicting replies, cooldown and recovery");
    }
}
