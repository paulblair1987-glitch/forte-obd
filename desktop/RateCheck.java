package com.fortegt.obd;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;

/** Deterministic timing replay. The new commands have no on-car measurements yet. */
public final class RateCheck {
    static List<String> fixture(String name)throws Exception{
        return Files.readAllLines(Paths.get(System.getProperty("forte.fixtures","test/fixtures"),name),StandardCharsets.US_ASCII);
    }
    static final String five="00C\r0:410C0C800B20\r1:0D0011206282\r";
    static class Sim implements Obd.Adapter {
        int[] engine;
        int[][] can;
        int step,cycle,component;
        boolean grouped,shortOK;
        int dctRows,backoff;
        long now=100000;
        Sim(boolean grouped,boolean shortOK)throws Exception {
            this.grouped=grouped;this.shortOK=shortOK;
            engine=fixture("engine-ms.txt").stream().mapToInt(Integer::parseInt).toArray();
            can=fixture("lx-cycles.tsv").stream().map(x->Arrays.stream(x.split("\t")).mapToInt(Integer::parseInt).toArray()).toArray(int[][]::new);
        }
        void log(String e,String detail){
            if(e.equals("dct"))dctRows++;
            if(e.equals("dct_state")&&detail.startsWith("Cooling"))backoff++;
        }
        public String exchange(String c,int timeout){
            if(c.equals("ATDPN")){now+=8;return "A6";}
            if(c.equals("ATH1")){component=1;now+=can[cycle%can.length][0];return "OK";}
            if(component>0){
                int[] row=can[cycle%can.length];
                if(c.equals("ATH0")){now+=row[4];cycle++;component=0;return "OK";}
                if(c.equals("ATSH7E1")){now+=row[1];return "OK";}
                if(c.equals("ATSH7DF")){now+=row[3];return "OK";}
                if(c.equals(Dct.READ)||c.equals(Dct.SHORT)){
                    now+=row[2];return c.equals(Dct.SHORT)&&!shortOK?"?":DctCheck.parked;
                }
                throw new AssertionError("Unexpected command during DCT read "+c);
            }
            if(c.startsWith("AT")){now+=7;return "OK";}
            now+=engine[step++%engine.length];
            if(c.equals(ScanLoop.BUNDLE)){
                now+=12;return grouped?five:"NO DATA";
            }
            return Preview2Check.fixture(c,timeout);
        }
    }
    static void benchmark(int profile,boolean fast,boolean compact)throws Exception{
        Sim s=new Sim(fast,compact);
        Telemetry t=new Telemetry();
        ScanLoop loop=new ScanLoop(s,()->s.now,s::log,msg->{},t,"test");
        loop.select(profile);loop.prime(true);loop.startDct(true);
        // Exercise the historical transport in the synthetic benchmark only.
        loop.transmission.tryShort=compact;
        long end=s.now+12000;
        while(s.now<end){long sleep=loop.step();s.now+=sleep;}
        long begin=s.now;
        int r=t.count(12),v=t.count(13),m=t.count(11),d=s.dctRows;
        int[] secondary={52,68,35,6,14,5,15,51};
        int[] count=Arrays.stream(secondary).map(t::count).toArray();
        long maxGap=0;
        while(s.now<begin+120000){
            long sleep=loop.step();s.now+=sleep;
            maxGap=Math.max(maxGap,t.age(12,s.now));
        }
        double sec=(s.now-begin)/1000.;
        if(!compact)assert s.backoff>=1:"missed slow cycle";
        if(profile==Profiles.PERF&&fast&&compact){
            assert (s.dctRows-d)/sec>=3&& (t.count(12)-r)/sec>=5&& (t.count(11)-m)/sec>=5;
        }
        if(profile==Profiles.TUNE&&fast&&compact){
            for(int j=0;j<4;j++)assert (t.count(secondary[j])-count[j])/sec>=1.20;
            assert (t.count(12)-r)/sec>=4 && (s.dctRows-d)/sec>=2;
        }
        assert s.dctRows>d&&loop.transmission.passes==3&&!loop.transmission.disabled;
        assert loop.transmission.shortRead==compact&&loop.bundle==fast;
        assert t.count(51)>4&&t.count(5)>2&&t.count(15)>2;
        if(profile==Profiles.LAB)for(int p:Profiles.EXTRA)if(t.supports(p))assert t.count(p)>1:"starved PID "+p;
        System.out.printf(Locale.US,"SIM %-11s %-7s %-7s  RPM %.2f  MAP %.2f  mph %.2f  DCT %.2f Hz  backoff %d%n",
            Profiles.LABEL[profile],fast?"five":"two+3",compact?"LX":"classic",
            (t.count(12)-r)/sec,(t.count(11)-m)/sec,(t.count(13)-v)/sec,(s.dctRows-d)/sec,s.backoff);
        System.out.printf(Locale.US,"  Max RPM age %d ms; Hz",maxGap);
        for(int j=0;j<count.length;j++)System.out.printf(Locale.US," %02X=%.2f",secondary[j],(t.count(secondary[j])-count[j])/sec);
        System.out.println();
    }
    static void exports()throws Exception{
        Path dir=Files.createTempDirectory("dct55");
        Path part=dir.resolve("0001.csv");
        List<String> rows=new ArrayList<>();
        DctCheck.Fake f=new DctCheck.Fake();
        Dct d=new Dct(f,()->f.now,(e,v)->rows.add(e+",111,222,0,\""+v+"\""),f.t);
        f.check=d;
        f.payload=DctCheck.elm(DctCheck.rawPark+"");
        for(int i=0;i<3;i++)f.tick(0);
        f.payload=DctCheck.elm(DctCheck.rawPark.replace("C40D01000000","C40D01000303"));
        f.tick(40);f.tick(42);
        f.delay=200;f.tick(42);
        assert rows.stream().anyMatch(r->r.startsWith("dct_discard,"));
        Files.write(part,rows,StandardCharsets.UTF_8);
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        DriveLog.zip(dir.toFile(),buf);
        int n=0;
        try(ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(buf.toByteArray()))){
            ZipEntry e;
            while((e=z.getNextEntry())!=null)if(e.getName().startsWith("DCT")){
                n++;
                BufferedReader r=new BufferedReader(new InputStreamReader(z,"UTF-8"));
                int cols=r.readLine().split(",").length;String line;int hits=0;
                while((line=r.readLine())!=null){assert line.split(",",-1).length==cols;hits++;}
                assert hits>0;
            }
        }
        assert n==6;
        Files.delete(part);Files.delete(dir);
    }
    static void trials()throws Exception{
        for(String row:fixture("temperature.tsv")){
            String[] v=row.split("\t");
            Dct.Sample d=Dct.parse(DctCheck.elm(v[0]),100);
            assert d.degrees(1).equals(v[1])&&d.degrees(2).equals(v[2]);
        }
        assert fixture("temperature.tsv").size()==38;
        int count=0;
        for(String reply:fixture("lx-replies.txt")){assert Dct.parse(reply.replace('|','\r'),100)!=null;count++;}
        assert count==132;
        assert !Dct.permits("STPX H:7E1,D:2201A5,R:1")&&!Obd.allowed(Dct.SHORT);
        assert ScanLoop.decodeBundle(five)[0]==800;
        for(String invalid:new String[]{five+five,five.replace("00C","00B"),five.replace("1:","2:"),five.replace("1162","1112").replace("1120","1220"),"NO DATA"})
            assert ScanLoop.decodeBundle(invalid)==null;
        DctCheck.Fake f=new DctCheck.Fake();
        f.tick(0);f.tick(0);f.tick(0);
        f.delay=139;f.tick(35);
        assert f.t.transmission(f.now)!=null&&!f.check.disabled&&f.check.slowStreak==1;
        int n=f.cmds.size();f.check.poll();assert f.cmds.size()==n;
        f.delay=18;f.tick(35);assert f.t.dct!=null&&f.check.slowStreak==0;
        f.delay=140;for(int k=0;k<3;k++){f.now+=2200;f.tick(35);}
        assert f.check.disabled&&f.t.dct==null;
        Sim regular=new Sim(true,true);
        ScanLoop plain=new ScanLoop(regular,()->regular.now,regular::log,msg->{},new Telemetry(),"noopt");
        plain.prime(false);plain.startDct(false);
        long limit=regular.now+8000;
        while(regular.now<limit){long delay=plain.step();regular.now+=delay;}
        assert !plain.bundle&&!plain.transmission.shortRead&&regular.dctRows>1;
        Sim sim=new Sim(true,true);
        Telemetry t=new Telemetry();
        ScanLoop loop=new ScanLoop(sim,()->sim.now,sim::log,msg->{},t,"test");
        loop.prime(true);loop.startDct(true);
        assert loop.bundle;
        sim.grouped=false;
        long stop=sim.now+9000;
        while(sim.now<stop){long delay=loop.step();sim.now+=delay;}
        assert !loop.bundle&&!loop.transmission.shortRead&&t.count(12)>10;
        assert t.transmission(sim.now)!=null&&t.gearAge(sim.now)==sim.now-t.dct.time;
        assert t.gearAge(t.dct.time+Dct.TTL+1)==-1;
        exports();
        System.out.println("PASS temperatures (38), LX blocks (132), single late cycle recovery, sustained backoff, fixed command filters, bundled data validation, CSV shape");
    }
    public static void main(String[] args)throws Exception{
        N75Check.main(args);
        Release59Check.run();
        Release510Check.run();
        ReliabilityCheck.run();
        trials();
        for(int profile:new int[]{Profiles.PERF,Profiles.LAB,Profiles.TUNE,Profiles.FUEL}){
            benchmark(profile,true,true);benchmark(profile,true,false);
            benchmark(profile,false,true);benchmark(profile,false,false);
        }
    }
}
