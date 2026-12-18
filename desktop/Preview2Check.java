package com.fortegt.obd;
import java.io.*;
import java.util.*;
public final class Preview2Check {
    static String one="410100040000",two="41010007E500";
    static void monitor(){
        for(String vehicle:new String[]{AutoStartPolicy.GT,AutoStartPolicy.OTHER,"",null}){
            for(int flags=0;flags<8;flags++){
                boolean actual=AutoStartPolicy.allowDct(vehicle,(flags&2)!=0,
                    (flags&1)==0?(flags&4)!=0:AutoStartPolicy.isLx((flags&4)!=0?"OBDLink LX":null));
                assert actual==(AutoStartPolicy.GT.equals(vehicle)&&(flags&6)==6);
            }
        }
        System.out.println("PASS 32 vehicle, manual/automatic start, DCT consent and request cases");
        for(String raw:new String[]{one+"\r"+two,two+"\n"+one,"0101\r41 01 00 04 00 00\r"+two+">"}){
            Obd.Monitor m=Obd.monitor(raw);
            assert m.status==0&&m.readiness.equals("MULTI");
            assert Obd.payload(raw,1,4)==null;
        }
        assert Obd.monitor(one+"\r"+one).readiness.equals("00040000");
        assert Obd.monitor("410182040000").status==130;
        assert Obd.monitor(one+"\r41018007E500").status==null;
        assert Obd.monitor(one+"\r41010107E500").status==null;
        assert Obd.monitor("NO DATA").status==null;
        assert Obd.monitor(one+"\r41010007").status==null;
        assert Obd.monitor("4101000FXX00").status==null;
    }
    static DriveStream.Frame frame(DriveStream s,long now)throws Exception{
        return new DriveStream.Frame(AlphaCheck.input(s.snapshot(now,1)),1);
    }
    static void timing()throws Exception{
        Telemetry a=new Telemetry(),b=new Telemetry();
        boolean[] ok=new boolean[256];ok[12]=ok[13]=ok[11]=true;
        a.configure(ok,"");b.configure(ok,"");
        DriveStream tx=new DriveStream("test",a),rx=new DriveStream("test",b);
        List<String> events=new ArrayList<>();
        ScanLoop.Log log=(e,d)->events.add(e);
        for(int p:new int[]{12,13,11})tx.publish(p,5.,1000,null,"");
        assert rx.apply(frame(tx,1000),5000,50,log)==3;
        for(int p:new int[]{12,13,11})tx.publish(p,7.,1100,null,"");
        // The next estimate is earlier despite the newer sequence.
        assert rx.apply(frame(tx,1300),5300,180,log)==0;
        assert Collections.frequency(events,"timing_hold")==3;
        for(int p:new int[]{12,13,11}){
            assert b.get(p,5300)==5&&b.age(p,5300)==350&&b.count(p)==1;
            assert b.get(p,6451)==null;
        }
        tx.publish(12,10.,3000,null,"");
        assert rx.apply(frame(tx,3000),7000,30,log)==1;
        tx.publish(12,null,3100,null,"");
        rx.apply(frame(tx,3150),7100,250,log);
        assert b.get(12,7100)==null;
        tx.publish(12,10.,3200,null,"");
        rx.apply(frame(tx,3200),7200,30,log);
        tx.publish(12,11.,3300,null,"");
        rx.apply(frame(tx,3300),7350,1600,log);
        assert b.get(12,7350)==null;
    }
    static boolean reject;
    static int probes;
    static String fixture(String c,int ms){
        if(c.equals("010D110E")||c.equals("014423")){
            probes++;
            if(reject){BetaCheck.now+=70;return "NO DATA";}
        }
        if(c.equals("0101")){BetaCheck.now+=70;return one+"\r"+two;}
        return BetaCheck.fixture(c,ms);
    }
    static ScanLoop loop(boolean groups)throws Exception{
        ScanLoop l=new ScanLoop(Preview2Check::fixture,()->BetaCheck.now,(e,d)->{},s->{},new Telemetry(),"test");
        l.select(Profiles.TUNE);l.prime(groups);return l;
    }
    static void n75()throws Exception{
        assert ScanLoop.decode(3,"41448000230189")[0]==1.;
        assert ScanLoop.decode(3,"41448000230189")[1]==3930*Obd.PSI_PER_KPA;
        for(String s:new String[]{"414480002301","4144800023018900","4144FFFF230189","41230189448000","NO DATA","41448000230189\r41448000230190"})
            assert ScanLoop.decode(3,s)==null;
        assert ScanLoop.decode(4,"410D0011200E80")[2]==0;
        assert ScanLoop.decode(4,"410D0011206282")==null;
        ScanLoop l=loop(true);BetaCheck.step(l,18000);
        assert l.railGroup&&l.timingGroup&&l.data.hz(35)>1.3&&l.data.hz(14)>3.5;
        reject=true;BetaCheck.step(l,4000);
        assert !l.railGroup&&!l.timingGroup;
        int tries=probes;
        BetaCheck.step(l,6000);
        assert probes==tries&&l.data.get(35,BetaCheck.now)!=null&&l.data.get(68,BetaCheck.now)!=null;
        reject=false;BetaCheck.step(l,35000);
        assert l.railGroup&&l.timingGroup;
        l.select(Profiles.CHECK);BetaCheck.step(l,10000);
        assert "MULTI".equals(l.readiness)&&l.data.count(1)>0&&l.data.get(1,BetaCheck.now)==0;
        probes=0; l=loop(false);BetaCheck.step(l,30000);assert probes==0;
        AlphaCheck.moving=true;l=loop(true);BetaCheck.step(l,35000);
        assert probes==0;AlphaCheck.moving=false;
    }
    static void automatic(){
        assert AutoStartPolicy.eligible(true,false,true,"K","K","L",1000,-1);
        assert AutoStartPolicy.eligible(true,false,true,"K","K","L",1000,8000);
        assert !AutoStartPolicy.eligible(false,false,true,"K","K","L",1000,-1);
        assert !AutoStartPolicy.eligible(true,true,true,"K","K","L",1000,-1);
        assert !AutoStartPolicy.eligible(true,false,false,"K","K","L",1000,-1);
        assert !AutoStartPolicy.eligible(true,false,true,"K","X","L",1000,-1);
        assert !AutoStartPolicy.eligible(true,false,true,"K","K","K",1000,-1);
        assert !AutoStartPolicy.eligible(true,false,true,"K","K","L",1000,990);
        assert AutoStartPolicy.eligible(true,false,true,"K","K","L",91000,990);
    }
    public static void main(String[] args)throws Exception{
        monitor();timing();automatic();n75();
        System.out.println("PASS MIL agreement and conflicts, timing holds and expiry, auto-start policy, N75 verification, fallback, retest, moving and opt-out");
    }
}
