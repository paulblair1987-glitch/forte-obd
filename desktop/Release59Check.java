package com.fortegt.obd;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.zip.*;

final class Release59Check {
    static void run()throws Exception{
        assert Profiles.validRatio(1410)&&!Profiles.validRatio(0)&&!Profiles.validRatio(2501);
        assert "14.10".equals(Profiles.mix(1.,1410))&&"0.900".equals(Profiles.mix(.9,0));
        assert Profiles.mix(null,1470).equals("—")&&Profiles.note("x\n;\"y").equals("x   y");
        assert Profiles.decode(35,new byte[]{0,0})==null&&Profiles.decode(35,new byte[]{-1,-1})==null;
        assert ScanLoop.decode(3,"4144800023FFFF")==null;
        assert ScanLoop.decode(3,"41448000230000")==null;
        long now=50000;
        Telemetry data=Telemetry.demo(now);data.resetPeaks();data.ratio=1410;data.showAfr=false;
        data.put(12,700.,now);data.put(12,800.,now+1);data.put(12,null,now+2);
        assert data.minimum(12)==700&&data.peak(12)==800;
        data.resetPeaks();assert data.minimum(12)==null&&data.peak(12)==null;
        boolean[] support=new boolean[256];support[52]=true;data.configure(support,"00: 00000000");
        DriveStream sender=new DriveStream(UUID.randomUUID().toString(),data);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();sender.header(new DataOutputStream(bytes));
        Telemetry radio=new Telemetry();DriveStream.readHeader(AlphaCheck.input(bytes.toByteArray()),radio);
        assert radio.ratio==1410&&!radio.showAfr;
        byte[] old=bytes.toByteArray();old[3]=4;
        try{DriveStream.readHeader(AlphaCheck.input(old),radio);throw new AssertionError();}
        catch(IOException ok){assert ok.getMessage().contains("0.5.12");}
        DctCheck.Fake f=new DctCheck.Fake();f.t.put(12,1900.,f.now);f.t.put(13,0.,f.now);
        f.check.poll();assert f.cmds.isEmpty()&&!f.check.disabled;
        f.tick(0);f.tick(0);f.tick(0);assert f.t.dct!=null;
        Dct.Sample prior=f.t.dct;f.payload=DctCheck.parked.split("\r")[0];f.tick(0);
        assert !f.check.disabled&&prior==f.t.dct;
        f.payload=DctCheck.parked;f.tick(0);assert f.t.dct!=prior&&!f.check.disabled;
        f.payload=DctCheck.parked.replace("7E9","7EA");f.tick(0);assert f.check.disabled;
        class Mixed extends RateCheck.Sim {
            int calls;
            Mixed()throws Exception{super(false,false);}
            public String exchange(String c,int ms){
                String value=super.exchange(c,ms);
                return !c.equals("0134")?value:++calls%2==1?"NO DATA":"4134FFFF8000";
            }
        }
        Mixed sim=new Mixed();ScanLoop loop=new ScanLoop(sim,()->sim.now,sim::log,s->{},new Telemetry(),"test");
        loop.select(Profiles.FUEL);loop.prime(true);
        long start=sim.now;
        while(sim.now-start<10000){if(sim.calls==3&&loop.data.profile==Profiles.FUEL)loop.select(Profiles.TUNE);long w=loop.step();sim.now+=w;}
        assert sim.calls==3&&loop.data.get(52,sim.now)==null:sim.calls;
        File dir=Files.createTempDirectory("gt59").toFile(),file=new File(dir,"0001.csv");
        try{
            String[] lines={"fuel,1,1,0,\"1410\"","profile,2,2,0,\"Fueling;mask=0\"","sample,3,3,0,\"1;52;1.0;3\"",
                "sample,4,4,0,\"2;68;0.9;4\"","sample,5,5,0,\"3;12;700;5\"","sample,6,6,0,\"4;52;NA;6\"",
                "sample,7,7,0,\"5;12;710;7\"","sample,8,8,0,\"6;52;0.98;8\"",
                "dct_discard,9,9,0,\"9;P/N;P/N;700;700;700;100;100;500;650;112;113\"","end,10,10,0,"};
            Files.write(file.toPath(),Arrays.asList(lines),StandardCharsets.UTF_8);
            File[] parts={file};StringWriter csv=new StringWriter();
            DriveMetrics.analyze(parts,csv);
            String[] rows=csv.toString().split("\n");
            assert rows[1].contains("Fueling")&&rows[1].endsWith(",14.1,14.1,12.69"):rows[1];
            assert rows[2].endsWith(",14.1,,12.69"):rows[2];
            String html=DriveReport.generate(parts);
            assert html.contains("<svg")&&html.contains("14.10")&&html.contains("Measured · 2")&&html.contains("Commanded · 1");
            ByteArrayOutputStream zip=new ByteArrayOutputStream();DriveLog.zip(dir,zip);
            boolean discarded=false;
            try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(zip.toByteArray()))){
                ZipEntry e;while((e=in.getNextEntry())!=null)if(e.getName().equals("DCT-discarded.csv")){
                    BufferedReader r=new BufferedReader(new InputStreamReader(in,"UTF-8"));r.readLine();discarded=r.readLine().endsWith(",112,113");
                }
            }
            assert discarded;
        }finally{Files.deleteIfExists(file.toPath());Files.deleteIfExists(dir.toPath());}
        System.out.println("PASS 0.5.11 fuel units, rail masks, mixed cooldown, protocol guard, extrema, DCT wait and recovery, CSV and AFR chart");
    }
}
