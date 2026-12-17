package com.fortegt.obd;
import java.io.*;
import java.util.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;

final class Release510Check {
    private static class Idle extends RateCheck.Sim{
        boolean high=true;
        int probes;
        Idle()throws Exception{super(true,false);}
        public String exchange(String cmd,int timeout){
            String r=super.exchange(cmd,timeout);
            if(cmd.equals(ScanLoop.BUNDLE)){probes++;return r.trim()+"AA\r";}
            return high&&cmd.equals("010C")?"410C1C20":r;
        }
    }
    private static void idle(boolean optimize)throws Exception{
        Idle s=new Idle();
        ScanLoop l=new ScanLoop(s,()->s.now,s::log,v->{},new Telemetry(),"idle");
        l.select(Profiles.FUEL);l.prime(optimize);l.startDct(optimize);
        long start=s.now;
        while(s.now<start+6000){long wait=l.step();s.now+=wait;}
        assert s.probes==0;
        s.high=false;
        while(s.now<start+96000){long wait=l.step();s.now+=wait;}
        assert l.transmission.passes==3&&!l.transmission.disabled;
        assert optimize?(s.probes>0&&l.bundle):s.probes==0:"idle recovery "+s.probes;
    }
    private static void relay(int pid)throws Exception{
        Telemetry a=new Telemetry(),b=new Telemetry();boolean[] support=new boolean[256];support[pid]=true;
        a.configure(support,"00: 00000000");
        DriveStream tx=new DriveStream(UUID.randomUUID().toString(),a);
        ByteArrayOutputStream buf=new ByteArrayOutputStream();tx.header(new DataOutputStream(buf));
        DriveStream rx=DriveStream.readHeader(AlphaCheck.input(buf.toByteArray()),b);
        ArrayList<String> events=new ArrayList<>();
        for(int i=1;i<=4;i++){
            long n=10000+100*i;
            Double v=i==3?null:Double.valueOf(i);
            tx.publish(pid,v,n,null,"");
            int delay=i==2?240:i==4?3000:10;
            rx.apply(new DriveStream.Frame(AlphaCheck.input(tx.snapshot(n,i)),i),n+(i==4?3000:0),delay,(e,d)->events.add(e));
            if(i==2){
                assert b.count(pid)==1&&b.get(pid,n)==1.0&&b.age(pid,n)==110;
                assert b.fuelState(pid,n).contains("Held")&&b.get(pid,n+2600)==null;
            }
            if(i>=3)assert b.get(pid,n+delay)==null;
        }
        assert events.containsAll(Arrays.asList("timing_hold","fuel_unavailable","fuel_expired")):events;
    }
    private static void report()throws Exception{
        Path dir=Files.createTempDirectory("drive510"),file=dir.resolve("drive.csv");
        try{
            Files.write(file,Arrays.asList("sample,1,100,0,\"1;52;1.3;100\"","screen,1,110,0,\"off\"",
                "sample,1,125,0,\"2;52;NA;125\"","slow_request,1,129,0,\"010C;501\"","viewer,1,150,0,\"attached\"",
                "sample,1,200,0,\"3;52;1.0;200\"","note,1,200,0,\"<script>\"","end,1,210,0,"),StandardCharsets.UTF_8);
            File[] fs=UsbCsvExport.collect(dir.toFile(),dir.resolve("absent").toFile());assert fs.length==1;
            String html=DriveReport.generate(fs);
            assert html.contains("Lambda review flags 1")&&html.contains("Fuel gaps 1")&&html.contains("350 ms 1")
                &&html.contains("10.00 Hz")&&html.contains("M523 ")&&!html.contains("<script>");
        }finally{Files.deleteIfExists(file);Files.deleteIfExists(dir);}
    }
    public static void main(String[] args)throws Exception{run();}
    private static void batch()throws Exception{
        Path root=Files.createTempDirectory("bundle510");
        try{
            for(int i=0;i<2;i++){
                Path drive=Files.createDirectory(root.resolve("Drive-"+i+"-"+UUID.randomUUID()));
                Files.write(drive.resolve("0001.csv"),Arrays.asList("sample,1,100,0,\"1;12;701;100\"","end,1,101,0,"),StandardCharsets.UTF_8);
            }
            ByteArrayOutputStream bytes=new ByteArrayOutputStream();
            DriveLog.zipAll(DriveLog.sessions(root.toFile()),bytes);
            int n=0;
            try(java.util.zip.ZipInputStream outer=new java.util.zip.ZipInputStream(AlphaCheck.input(bytes.toByteArray()))){
                while(outer.getNextEntry()!=null){
                    ByteArrayOutputStream raw=new ByteArrayOutputStream();
                    byte[] b=new byte[4096];int len;
                    while((len=outer.read(b))!=-1)raw.write(b,0,len);
                    try(java.util.zip.ZipInputStream inner=new java.util.zip.ZipInputStream(AlphaCheck.input(raw.toByteArray()))){
                        Set<String> entries=new HashSet<>();java.util.zip.ZipEntry e;
                        while((e=inner.getNextEntry())!=null)entries.add(e.getName());
                        assert entries.contains("Telemetry.csv")&&entries.contains("Drive-review.html");
                    }
                    n++;
                }
            }
            assert n==2;
        }finally{
            for(File f:DriveLog.sessions(root.toFile())){
                Files.deleteIfExists(f.toPath().resolve("0001.csv"));Files.deleteIfExists(f.toPath());
            }
            Files.deleteIfExists(root);
        }
    }
    static void run()throws Exception{
        String[] rows={"00C\r0:410C0AF60B24\r1:0D0011206284AA","00C\r0:410C0D9C0B38\r1:0D001128628CAA","00C\r0:410C0B4A0B22\r1:0D00111F6286AA"};
        for(String r:rows){
            assert ScanLoop.decodeBundle(r)!=null;
            assert ScanLoop.decodeBundle(r+"AA")==null&&ScanLoop.decodeBundle(r.replace("AA","AB"))==null;
            assert ScanLoop.decodeBundle(r.replace("00C","00D"))==null&&ScanLoop.decodeBundle(r.replace("0D00","1100"))==null;
        }
        assert Math.abs(ScanLoop.decodeBundle(rows[1])[1]-6.0915849834)>1.5;
        assert ScanLoop.decode(3,"4144800023FFFF",true)[0]==1.&&ScanLoop.decode(3,"4144800023FFFF",true)[1]==null;
        assert ScanLoop.decode(3,"4144FFFF230000")==null;
        String first="7E910316201A4FFFFFF";
        assert Dct.truncated(first)&&!Dct.truncated(first+"\r7E92211223344556677");
        DctCheck.Fake f=new DctCheck.Fake();f.payload=first;f.tick(0);
        assert !f.check.disabled&&f.t.dct==null;f.payload=DctCheck.parked;f.tick(0);f.tick(0);
        assert f.t.dct==null;f.tick(0);assert f.t.dct!=null;
        DctCheck.Fake g=new DctCheck.Fake();g.payload=first;g.tick(0);g.tick(0);g.tick(0);assert !g.check.disabled;g.tick(0);assert g.check.disabled;
        assert RelayProtocol.returnAllowed(900001,1,"A","A")&&!RelayProtocol.returnAllowed(900002,1,"A","A")
            &&!RelayProtocol.returnAllowed(1,2,"A","A")&&!RelayProtocol.returnAllowed(2,1,"A","B");
        for(int p:new int[]{52,68,35})relay(p);
        PerformanceLog.History h=new PerformanceLog.History();h.count=2;h.state="usb_export";
        assert h.saveState().equals("Incomplete");h.declared=2;assert h.saveState().equals("Saved");
        h.dropped=2;assert h.saveState().contains("drops");
        idle(true);idle(false);report();batch();
        System.out.println("PASS 0.5.11 LX padding, idle recovery, opt-out, delayed fuel, DCT retry limits, return window, USB and report markers");
    }
}
