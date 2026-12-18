package com.fortegt.obd;
import java.io.*;
import java.util.*;
public final class BetaCheck {
    static long now=25000;
    static boolean late,badFuel;
    static int injectedGroupDelay;
    static int extras;
    static final List<String> events=new ArrayList<>();
    static String fixture(String c,int ms){
        now+=67;
        if(c.equals("010C0B")&&late){late=false;now+=injectedGroupDelay;}
        if(c.equals("010D110E"))return "410D0011200E80";
        if(c.equals("014423"))return "41448080238080";
        if(c.equals("01060745"))return badFuel?"4106800780":"41068007804580";
        if(Profiles.command(c)){
            extras++;
            int pid=Integer.parseInt(c.substring(2),16);
            String raw="80808080".substring(0,2*Profiles.length(pid));
            return "41"+c.substring(2)+raw;
        }
        return AlphaCheck.reply(c,ms);
    }
    static ScanLoop make()throws Exception{
        ScanLoop x=new ScanLoop(BetaCheck::fixture,()->now,(a,b)->{if(a.equals("fallback")||a.equals("recovered")||a.equals("group_late"))events.add(a);},s->{},new Telemetry(),UUID.randomUUID().toString());
        x.prime(true);return x;
    }
    static void step(ScanLoop l,long ms)throws Exception{
        long end=now+ms;while(now<end){long w=l.step();now+=w;}
    }
    static void checkProfiles()throws Exception{
        for(int i=0;i<Profiles.LABEL.length;i++){
            extras=0;ScanLoop l=make();l.select(i);step(l,90000);
            Telemetry t=l.data;
            System.out.printf(Locale.US,"SIM 67 ms | %-12s RPM %.2f Hz   speed %.2f Hz   lambda %.2f Hz   target %.2f Hz   rail %.2f Hz   trims %.2f Hz   extras %d%n",Profiles.LABEL[i],t.hz(12),t.hz(13),t.hz(52),t.hz(68),t.hz(35),t.hz(6),extras);
            assert t.recentHz(12,now)>2.3&&t.recentHz(12,now+9000)==0;assert t.hz(12)>2.4&&t.hz(13)>2.4;
            if(i==4)assert extras==0;
            for(int p:Profiles.EXTRA)assert (t.count(p)>0)==(Profiles.cadence(i,p,l.custom)>0&&t.supports(p)):i+" pid "+p;
            if(i==2)assert t.hz(52)>1&&t.hz(69)>.6&&t.hz(6)>.6;
            if(i==4)assert t.count(5)==0&&t.count(51)>5;
            ByteArrayOutputStream h=new ByteArrayOutputStream();
            l.stream.header(new DataOutputStream(h));
            DriveStream r=DriveStream.readHeader(new DataInputStream(new ByteArrayInputStream(h.toByteArray())),new Telemetry());
            int[] layout=new int[12];
            for(int k=0;k<12;k++)layout[k]=Tiles.pack(Tiles.DEFAULT[k],k%4);
            l.data.layout=layout;
            byte[] bytes=l.stream.snapshot(now,1);
            DriveStream.Frame f=new DriveStream.Frame(new DataInputStream(new ByteArrayInputStream(bytes)),1);
            r.apply(f,now,0,(e,v)->{});
            assert r.data.profile==i&&Arrays.equals(r.data.layout,layout);
            byte[] malformed=bytes.clone();malformed[malformed.length-1]=(byte)255;
            try{new DriveStream.Frame(new DataInputStream(new ByteArrayInputStream(malformed)),1);throw new AssertionError();}catch(IOException good){}
            for(int p:Profiles.ALL)assert Objects.equals(t.get(p,now),r.data.get(p,now));
            assert f.phoneNow==now; bytes[12]=99;
            try{new DriveStream.Frame(new DataInputStream(new ByteArrayInputStream(bytes)),1);throw new AssertionError();}catch(IOException good){}
        }
        ScanLoop l=make();String id=l.stream.id;
        for(int i=0;i<Profiles.LABEL.length;i++){l.data.requested.set(i);step(l,6000);assert l.data.profile==i&&id.equals(l.stream.id);}
        l.select(2);step(l,6000);assert l.fuelGroup&&l.railGroup&&l.timingGroup;
        badFuel=true;step(l,3000);assert !l.fuelGroup;
        badFuel=false;step(l,40000);assert l.fuelGroup;
        l.select(0);events.clear();injectedGroupDelay=446;late=true;step(l,2000);
        assert events.contains("group_late")&&!events.contains("fallback")&&l.mode.equals("Grouped");
        injectedGroupDelay=974;late=true;step(l,5000);assert events.contains("fallback");
        step(l,9000);assert l.mode.equals("Grouped")&&events.contains("recovered");
    }
    public static void main(String[] args)throws Exception{
        assert ScanLoop.decode(2,"41078006804580")==null;assert !Profiles.command("04")&&!Profiles.command("0106\r04")&&!Profiles.command("0172");
        assert Profiles.decode(6,new byte[]{(byte)128})==0;
        assert Profiles.decode(7,new byte[]{(byte)137})==7.03125;
        assert Profiles.decode(69,new byte[]{4})>1.56;
        assert Profiles.decode(52,new byte[]{(byte)128,0,0,1})==1;
        assert Profiles.decode(52,new byte[]{(byte)128,0})==null;
        assert Profiles.decode(68,new byte[]{64,0})==.5;
        assert Profiles.decode(66,new byte[]{54,(byte)176})==14;
        assert Profiles.mil(130.).equals("ON / 2");
        assert Profiles.decode(35,new byte[]{0,100})==1000*Obd.PSI_PER_KPA;
        assert Profiles.decode(60,new byte[]{1,(byte)144})==32;
        assert Profiles.decode(70,new byte[]{40})==32;
        assert !Profiles.valid(-1)&&Profiles.valid(7)&&!Profiles.valid(8);
        assert Profiles.readiness("00070501").startsWith("4 of 5");
        assert Profiles.readiness("00170000").startsWith("2 of 3");
        assert Profiles.readiness("00080000").contains("Compression");
        checkProfiles();
        Telemetry t=Telemetry.demo(now);Alerts a=new Alerts();a.limit[0]=190;
        assert a.update(t,now).isEmpty();assert a.update(t,now+3100).isEmpty();t.put(5,195.,now+3200);assert !a.update(t,now+3200).isEmpty();assert a.update(t,now+14000).isEmpty();
        assert t.peak(12)!=null;t.resetPeaks();assert t.peak(12)==null;
        Telemetry range=new Telemetry();
        boolean[] rangeSupport=new boolean[256];
        rangeSupport[Telemetry.SPEED]=rangeSupport[Telemetry.BARO]=rangeSupport[Telemetry.MAP]=true;
        range.configure(rangeSupport,"test");
        assert Profiles.range(range,Telemetry.SPEED).equals("—");
        range.put(Telemetry.SPEED,0.,now);
        range.put(Telemetry.SPEED,40.,now+1);
        range.put(Telemetry.MAP,70.,now+1);
        assert Profiles.range(range,0).equals("—");
        range.put(Telemetry.BARO,100.,now+2);
        assert range.minimum(0)==-30.&&range.peak(0)==-30.;
        range.put(Telemetry.MAP,130.,now+3);
        assert range.minimum(Telemetry.SPEED)==0.&&range.peak(Telemetry.SPEED)==40.;
        assert range.minimum(0)<0.&&range.peak(0)>0.;
        assert range.get(Telemetry.SPEED,now+60000)==null&&!Profiles.range(range,Telemetry.SPEED).equals("—");
        range.resetPeaks();
        assert Profiles.range(range,Telemetry.SPEED).equals("—")&&Profiles.range(range,0).equals("—");
        System.out.println("PASS profiles, hot switching, sparse V3, 1041 ms fallback/recovery, limits, peaks and extras");
    }
}
