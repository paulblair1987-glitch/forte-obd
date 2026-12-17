package com.fortegt.obd;
import java.io.*;
import java.nio.file.*;
import java.nio.charset.StandardCharsets;
import java.util.*;

final class ReliabilityCheck {
    private static void stopDuring(String target,boolean compact)throws Exception{
        Dct.Link link=new Dct.Link();
        Path root=Files.createTempDirectory("forte-stop");
        DriveLog log=new DriveLog(root.toFile());
        DctCheck.Fake f=new DctCheck.Fake();
        boolean[] stop={false};
        f.check=new Dct((cmd,timeout)->{
            link.begin(cmd,stop[0]);
            String reply=f.exchange(cmd,timeout);
            if(cmd.equals(Dct.SHORT))reply=DctCheck.parked;
            if(cmd.equals(target)){stop[0]=true;log.write("stop_requested",target);}
            log.write("reply",cmd);
            link.complete(cmd,reply);
            return reply;
        },()->f.now,log,f.t);
        f.check.shortRead=compact;
        try{f.tick(0);}catch(IOException expected){assert stop[0]&&expected.getMessage().equals("LX closed");}
        assert stop[0]&&!link.incomplete();
        log.write("stop","done");log.finish();log.awaitClose();
        assert !log.writing()&&log.error.isEmpty();
        File session=DriveLog.sessions(root.toFile())[0];
        File part=DriveLog.parts(session)[0];
        String csv=new String(Files.readAllBytes(part.toPath()),StandardCharsets.UTF_8);
        assert csv.lastIndexOf("ATH0")>csv.indexOf("stop_requested,");
        if(!compact)assert csv.contains("ATSH7DF");
        assert csv.indexOf("stop,")>csv.lastIndexOf("ATH0");
        assert csv.indexOf("end,")>csv.indexOf("stop,");
        Files.delete(part.toPath());Files.delete(session.toPath());Files.delete(root);
    }
    private static void ordering()throws Exception{
        Telemetry a=new Telemetry(),b=new Telemetry();
        boolean[] support=new boolean[256];support[11]=support[12]=true;
        a.configure(support,"");b.configure(support,"");
        DriveStream tx=new DriveStream("tx",a),rx=new DriveStream("rx",b);
        tx.extended=rx.extended=true;
        for(int i=1;i<=3;i++){
            tx.publish(12,1000.*i,1000+i,null,"");tx.publish(11,5.*i,1000+i,null,"");
            a.acceptDct(Dct.parse(DctCheck.parked,i==3?999:1001));
            DriveStream.Frame frame=new DriveStream.Frame(DctCheck.stream(tx.snapshot(1000+i,i)),i,true);
            if(i==2)frame.ids[11]=1;
            try{rx.apply(frame,1000+i,0,(k,v)->{});assert i==1;}
            catch(IOException e){assert i>1;}
            assert b.get(12,1000+i)==1000.&&b.get(11,1000+i)==5.;
            assert Panel.value(b,258,1000+i,false)==0.;
        }
        assert Panel.value(b,258,2502,false)==null;
    }
    static void run()throws Exception{
        for(String cmd:new String[]{"ATH1","ATSH7E1",Dct.READ,"ATSH7DF","ATH0"})stopDuring(cmd,false);
        stopDuring(Dct.SHORT,true);
        Dct.Link link=new Dct.Link();link.begin("ATH1",false);link.lost();
        try{link.begin("ATH0",false);throw new AssertionError();}catch(IOException expected){assert link.incomplete();}
        link=new Dct.Link();link.begin("ATH1",false);link.complete("ATSH7DF","?");link.complete("ATH0","OK");
        assert link.incomplete();
        assert !AutoStartPolicy.eligible(true,false,true,null,"x","y",1,-1);
        assert !AutoStartPolicy.eligible(true,false,true,"x","x",null,1,-1);
        assert Obd.payload("410C1234\r410CFF",12,2)==null;
        assert Obd.payload("410C1234\rSTOPPED",12,2)==null;
        assert Obd.payload("010C\rSEARCHING...\r410C1234",12,2)!=null;
        ordering();
        DctCheck.Fake f=new DctCheck.Fake();
        for(int i=0;i<3;i++)f.tick(0);
        f.payload="NO DATA";f.tick(10);assert !f.check.disabled;
        f.payload=DctCheck.parked;f.tick(10);assert f.t.transmission(f.now)!=null;
        f.payload="BAD";f.tick(10);assert f.check.disabled;
        RateCheck.Sim s=new RateCheck.Sim(false,true);
        ScanLoop loop=new ScanLoop(s,()->s.now,s::log,m->{},new Telemetry(),"trial");
        loop.prime(true);loop.startDct(true);
        assert !loop.bundle;
        s.grouped=true;
        long until=s.now+38000;
        while(s.now<until){long wait=loop.step();s.now+=wait;}
        assert loop.bundle;
        System.out.println("PASS stop/restore journals, ambiguous link, rejected frames, expiry, PID interruptions, auto-start, bounded retry");
    }
}
