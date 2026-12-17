package com.fortegt.obd;
import java.io.*;
import java.util.*;

public final class AlphaCheck {
    static long now=10000;
    static boolean bad,late,moving,unsupported;
    static int groups;
    static String reply(String cmd,int timeout){
        now+=99;
        switch(cmd){
            case "0100":return unsupported?"410000180000":"4100BE3EA813";
            case "0120":return "4120A007F011";
            case "0140":return "4140FED08C01";
            case "0160":return "416060000001";
            case "0180":return "41800044000D";
            case "01A0":return "41A004000000";
            case "010C":return "410C0C80";
            case "010D":return moving?"410D40":"410D00";
            case "010B":return "410B20";
            case "0134":return "413480008000";
            case "0133":return "413364";
            case "0105":return "41056A";
            case "010F":return "410F40";
            case "0111":return "411120";
            case "010E":return "410E80";
            case "0162":return "416282";
            case "0163":return "4163015E";
            case "010C0B":groups++;if(late)now+=505;return bad?"NO DATA":"410C0C800B20\r";
            case "010D1162":groups++;return bad?"410D00":"410D0011206282";
            default:if(Arrays.asList(Obd.setupCommands()).contains(cmd))return "OK";
                throw new AssertionError(cmd);
        }
    }
    static ScanLoop create(boolean test)throws Exception{
        ScanLoop c=new ScanLoop(AlphaCheck::reply,()->now,(a,b)->{},s->{},new Telemetry(),UUID.randomUUID().toString());
        c.prime(test);return c;
    }
    static void run(ScanLoop c,int sec)throws Exception{
        long start=now;
        long[] prev=new long[256];
        ArrayList<Long> gaps=new ArrayList<>();
        while(now<start+sec*1000){

            long wait=c.step();now+=wait;
            for(int p:new int[]{12,13,11}){
                long sample=now-c.data.age(p,now);
                if(sample>prev[p]){
                    if(prev[p]!=0)gaps.add(sample-prev[p]);prev[p]=sample;
                }
            }
        }
        Collections.sort(gaps);
        System.out.printf(Locale.US,"Simulated LX 99 ms, %s. RPM %.2f, speed %.2f, MAP %.2f Hz, combined primary p95 %d ms%n",
            c.mode,c.data.hz(12),c.data.hz(13),c.data.hz(11),gaps.get(gaps.size()*95/100));
        for(int p:Obd.PIDS)if(c.data.supports(p))assert c.data.get(p,now)!=null:"stale "+p;
    }
    static DataInputStream input(byte[] b){return new DataInputStream(new ByteArrayInputStream(b));}
    public static void main(String[] args)throws Exception{
        for(String s:new String[]{"410C0C80","410C0C800B2000","410B200C0C80","410C0C800C20","410C0C800B20\r410C0C800B21","41\r0C0C800B20","NO DATA","410C0C800B2Z"})
            assert ScanLoop.decode(0,s)==null:s;
        assert !Obd.allowed("010C0B")&&!Obd.allowed("04");
        ScanLoop c=create(true);assert groups==2&&c.mode.equals("Grouped");run(c,120);
        ByteArrayOutputStream buf=new ByteArrayOutputStream();
        c.stream.header(new DataOutputStream(buf));
        DriveStream read=DriveStream.readHeader(input(buf.toByteArray()),new Telemetry());
        assert read.id.equals(c.stream.id);
        byte[] b=c.stream.snapshot(now,1);
        DriveStream.Frame f=new DriveStream.Frame(input(b),1);
        assert read.apply(f,900000,90,(e,d)->{})==11;
        assert read.data.get(52,900000)==1.;
        assert read.data.get(12,900000)==800;
        assert read.apply(f,900001,90,(e,d)->{})==0;
        assert read.data.get(12,901600)==null;
        assert read.data.count(12)==1;
        try{new DriveStream.Frame(input(Arrays.copyOf(b,40)),1);throw new AssertionError();}catch(EOFException good){}
        try{new DriveStream.Frame(input(b),2);throw new AssertionError();}catch(IOException good){}
        try{DriveStream.readHeader(input("FORTE/1\r".getBytes("UTF-8")),new Telemetry());throw new AssertionError();}catch(IOException good){}
        try{RelayProtocol.checkGreeting(input(buf.toByteArray()));throw new AssertionError();}catch(IOException good){}
        assert !RelayProtocol.ID.equals(DriveStream.ID);
        bad=true;for(int i=0;i<15;i++){long wait=c.step();now+=wait;}assert c.mode.equals("Single");bad=false;
        late=true;assert create(true).mode.equals("Speed group");late=false;
        moving=true;groups=0;run(create(true),120);assert groups==0;
        moving=false;unsupported=true;create(true);assert groups==0;
        SensorBus bus=new SensorBus((a,v)->{});
        assert bus.accept(SensorBus.Channel.GPS_MPH,100,100,40,1);
        assert !bus.accept(SensorBus.Channel.GPS_MPH,100,101,41,1);
        assert bus.accept(SensorBus.Channel.GPS_MPH,1100,1110,44,1);
        assert bus.gpsHz()==1;
        assert !bus.accept(SensorBus.Channel.MANIFOLD_PSI_ABS,100,100,Double.NaN,0);
        assert bus.accept(SensorBus.Channel.MANIFOLD_PSI_ABS,500,500,22,0.2);
        assert bus.accept(SensorBus.Channel.BARO_PSI_ABS,500,500,14,0.2);
        assert bus.boost(520)==8&&bus.boost(1200)==null;
        System.out.println("PASS grouped validation, fallback, packet age, version isolation, GPS and pressure inputs");
    }
}

