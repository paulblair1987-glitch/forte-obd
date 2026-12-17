package com.fortegt.obd;
import java.io.*;
import java.util.*;
import java.util.zip.*;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;

/** Reconstruct OBDLink header-on text from complete TCM payloads. No Bluetooth. */
public final class DctCheck {
    static String elm(String hex){
        StringBuilder lines=new StringBuilder("7E91031"+hex.substring(0,12)+"\r");
        String rest=hex.substring(12)+"AAAAAAAAAAAA";
        for(int i=0;i<7;i++)lines.append("7E92").append(i+1).append(rest,i*14,i*14+14).append('\r');
        return lines.toString();
    }
    static String rawPark="6201A4FFFFFF800AF00023000000000003E80AF00AF0C40D01000000"+repeat(21);
    static String parked=elm(rawPark);
    static String repeat(int n){StringBuilder s=new StringBuilder();while(n-->0)s.append("00");return s.toString();}
    static class Fake implements Obd.Adapter {
        long now=20000; int delay=15;
        String payload=parked,protocol="A6",fail="";
        final List<String> cmds=new ArrayList<>();
        Telemetry t=new Telemetry();
        Dct check;
        Fake(){
            boolean[] support=new boolean[256];support[12]=support[13]=true;
            t.liveMode();t.configure(support,"00: 00000000  ");
            check=new Dct(this,()->now,(e,v)->{},t);
        }
        void tick(int speed)throws Exception {
            tick(speed,700);
        }
        void tick(int speed,double rpm)throws Exception {
            now+=800;t.put(12,rpm,now);t.put(13,(double)speed,now);check.poll();
        }
        public String exchange(String cmd,int timeout)throws IOException{
            assert Dct.permits(cmd);
            cmds.add(cmd);now+=delay;
            return cmd.equals(fail)?"?":"ATDPN".equals(cmd)?protocol:Dct.READ.equals(cmd)?payload:"OK\r";
        }
    }
    static DataInputStream stream(byte[] b){return new DataInputStream(new ByteArrayInputStream(b));}
    static void checkRelay(Fake f)throws Exception{
        Telemetry radio=new Telemetry();
        DriveStream source=new DriveStream("00000000-0000-0000-0000-000000000000",f.t);
        source.extended=true;
        ByteArrayOutputStream header=new ByteArrayOutputStream();
        source.header(new DataOutputStream(header));
        DriveStream sink=DriveStream.readHeader(stream(header.toByteArray()),radio);
        assert sink.extended;
        byte[] packet=source.snapshot(f.now,1);
        DriveStream.Frame frame=new DriveStream.Frame(stream(packet),1,true);
        sink.apply(frame,10000,60,(e,v)->{});
        assert radio.transmission(10000).next==6&&radio.gear(10000)==7;
        assert radio.gearLabel().equals("TCM");
        assert radio.transmission(10000).even==-276.25;
        sink.apply(frame,11501,60,(e,v)->{});
        assert radio.gear(11501)==null;
        try{new DriveStream.Frame(stream(Arrays.copyOf(packet,packet.length-1)),1,true);throw new AssertionError();}
        catch(EOFException good){}
        packet[packet.length-49+26]=15;
        try{new DriveStream.Frame(stream(packet),1,true);throw new AssertionError();}
        catch(IOException good){}
        f.tick(1);
        sink.apply(new DriveStream.Frame(stream(source.snapshot(f.now,2)),2,true),12000,1600,(e,v)->{});
        assert radio.transmission(12000)==null;
    }
    public static void main(String[] args)throws Exception{
        assert AutoStartPolicy.attempts(true)==4&&AutoStartPolicy.attempts(false)==3;
        assert !Obd.allowed(Dct.READ)&&!Dct.permits("2201A5")&&!Dct.permits("ATSH7E0");
        Fake f=new Fake();f.tick(1);assert f.cmds.isEmpty()&&f.check.disabled;
        f=new Fake();f.protocol="A7";f.tick(0);assert f.check.disabled&&f.cmds.size()==1;
        f=new Fake();f.tick(0);f.tick(0);assert f.t.dct==null;
        f.tick(0);assert f.t.dct.current==0&&f.t.dct.rpm==700;
        assert f.t.dct.odd==700&&f.t.dct.even==700;
        assert f.cmds.subList(0,8).equals(Arrays.asList("ATDPN","ATCAF1","ATCFC1","ATH1","ATSH7E1","2201A4","ATSH7DF","ATH0"));
        f.payload=elm(rawPark.replace("0AF00AF0","0025FBAF").replace("C40D01000000","C40D01000706"));
        f.tick(55);assert f.t.dct.odd==9.25&&f.t.dct.current==7;
        checkRelay(f);
        Dct.Sample beforeGap=f.t.dct;
        f.payload="NO DATA";f.tick(60);assert !f.check.disabled&&f.t.dct==beforeGap;
        f.tick(60);assert !f.check.disabled&&f.t.transmission(f.now)==null;
        f.now+=500;
        f.tick(60);assert f.check.disabled&&f.t.dct==null;
        int n=f.cmds.size();f.tick(50);assert f.cmds.size()==n;
        assert f.cmds.get(n-2).equals("ATSH7DF")&&f.cmds.get(n-1).equals("ATH0");
        f=new Fake();f.fail="ATSH7DF";
        try{f.tick(0);throw new AssertionError();}catch(IOException good){}
        f=new Fake();f.delay=130;f.tick(0);assert !f.check.disabled&&f.t.dct==null;
        f.delay=10;f.now+=1200;f.tick(0);f.tick(0);f.tick(0);assert f.t.dct!=null;
        f=new Fake();f.tick(0);f.tick(4);assert f.check.disabled;
        for(String invalid:new String[]{parked.replace("7E9","7EA"),parked.replace("7E924","7E925"),
                parked+"NO DATA",parked+parked,parked.replace("6201A4","6201A5"),elm(rawPark.replace("C40D01000000","C40D01000F00"))})
            assert Dct.parse(invalid,100)==null;
        File dir=Files.createTempDirectory("dct-export").toFile();
        File part=new File(dir,"0001.csv");
        Files.write(part.toPath(),"dct,12000,500,0,\"433;7;6;1700.0;9.25;-276.25\"\n".getBytes("UTF-8"));
        ByteArrayOutputStream zip=new ByteArrayOutputStream();DriveLog.zip(dir,zip);
        boolean exported=false;
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(zip.toByteArray()))){
            ZipEntry entry;
            while((entry=in.getNextEntry())!=null)if(entry.getName().equals("DCT.csv")){
                BufferedReader reader=new BufferedReader(new InputStreamReader(in,"UTF-8"));
                assert reader.readLine().contains("c1_slip_rpm");
                assert reader.readLine().equals("12000,433,7,6,1700.0,9.25,-276.25,,");
                exported=true;
            }
        }
        assert exported;
        Files.delete(part.toPath());Files.delete(dir.toPath());
        System.out.println("PASS DCT gates, disabled reads, fallback, restoration, signed slip, extended relay, expiry and CSV export");
        if(args.length>=1){
            int count=0,differ=0;
            for(String line:Files.readAllLines(new File(args[0]).toPath(),StandardCharsets.US_ASCII)){
                String[] p=line.split("\t");
                Dct.Sample sample=Dct.parse(elm(p[0]),100);
                assert sample!=null&&Dct.gear(sample.current).equals(p[1])&&Dct.gear(sample.next).equals(p[2]);
                count++;if(sample.current!=sample.next)differ++;
            }
            assert count==2905&&differ==487;
            if(args.length==2){
                int compared=0;
                for(String line:Files.readAllLines(new File(args[1]).toPath(),StandardCharsets.US_ASCII)){
                    String[] p=line.split("\t");
                    Dct.Sample d=Dct.parse(elm(p[0]),100);
                    assert d!=null&&d.rpm==Double.parseDouble(p[1])&&d.odd==Double.parseDouble(p[2])&&d.even==Double.parseDouble(p[3]);
                    compared++;
                }
                assert compared==7398;
                System.out.println("PASS 7398 complete XTOOL blocks vs offline RPM and signed slip reference");
            }
            System.out.println("PASS 2905 XTOOL replay pairs through production parser, 487 diverging current and next");
        }
    }
}
