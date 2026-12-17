package com.fortegt.obd;
import java.io.*;
import java.util.zip.*;
public final class BetaJournalCheck {
    public static void main(String[] args)throws Exception{
        File dir=new File(args[0],"beta-stress");if(!dir.mkdirs())throw new IOException();
        DriveLog log=new DriveLog(dir);
        log.write("profile","N75;mask=15");
        log.write("readiness","MULTI");
        log.write("sample","0;1;0.0;90");
        log.write("sample","1;51;14;100");
        log.write("sample","2;52;1.0;200");
        log.write("sample","3;12;900;400");
        log.write("sample","4;11;20;400");
        log.write("sample","5;12;910;6000");
        log.write("motion","10;1000000000;3;0;0;9.80665");
        log.write("motion","10;1020000000;3;0;0;9.80665");
        for(int i=0;i<70000;i++){
            log.write("motion","1;"+(1000000000L+i*10000000L)+";3;0.025;0.071;9.81");
            if(i%100==0)Thread.sleep(2);
        }
        log.finish();
        for(int i=0;i<100&&log.writing();i++)Thread.sleep(50);
        assert !log.writing()&&log.error.isEmpty()&&log.dropped==0:log.error+" dropped "+log.dropped;
        File drive=DriveLog.sessions(dir)[0];File[] parts=DriveLog.parts(drive);
        assert parts.length>1;
        StringWriter out=new StringWriter();String info=DriveMetrics.analyze(parts,out).summary();
        assert info.contains("Off / 0")&&info.contains("Multiple replies"):info;
        String[] lines=out.toString().split("\n");
        assert lines.length==3;
        assert lines[1].contains(",N75,900.0,20.0,14.0,")&&lines[1].contains(",6.0,14.7,"):lines[1];
        assert lines[2].split(",",-1)[9].isEmpty();
        assert info.contains("100.00 Hz")&&info.contains("1.00 g")&&info.contains("50.00 Hz"):info;
        File target=new File(dir,"beta.zip");
        try(FileOutputStream z=new FileOutputStream(target)){DriveLog.zip(drive,z);}
        try(ZipFile archive=new ZipFile(target)){
            assert archive.size()==parts.length+4;
            assert archive.getEntry("Drive-Lab.html").getSize()>4000;
            assert archive.getEntry("Telemetry.csv").getSize()>300;
        }
        System.out.println("PASS 70002 motion records, segmented recovery, synchronized N75 export, stale blanks, motion rate and ZIP integrity");
    }
}