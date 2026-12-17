package com.fortegt.obd;
import java.io.*;
import java.util.zip.*;
import java.nio.file.*;

public final class DriveLogCheck {
    public static void main(String[] args)throws Exception{
        File archive=new File(args[0],"relay-logs");
        assert !ArchivedLogs.available(archive);
        Files.createDirectories(archive.toPath());
        Files.write(new File(archive,"unrelated.csv").toPath(),new byte[]{1});
        Files.createDirectories(new File(archive,"Relay-12-abcd.csv").toPath());
        assert !ArchivedLogs.available(archive);
        try{
            ArchivedLogs.zip(archive,new ByteArrayOutputStream());
            throw new AssertionError("Unexpected empty archive");
        }catch(IOException expected){}
        File csv=new File(archive,"Relay-1790000000000-09abcdef.csv");
        byte[] original="event,unix_ms\nend,123\n".getBytes("UTF-8");
        Files.write(csv.toPath(),original);
        assert ArchivedLogs.available(archive);
        ByteArrayOutputStream prior=new ByteArrayOutputStream();
        ArchivedLogs.zip(archive,prior);
        try(ZipInputStream zip=new ZipInputStream(new ByteArrayInputStream(prior.toByteArray()))){
            assert zip.getNextEntry().getName().equals(csv.getName());
            for(byte b:original)assert zip.read()==(b&255);
            assert zip.read()==-1 && zip.getNextEntry()==null;
        }
        assert java.util.Arrays.equals(original,Files.readAllBytes(csv.toPath()));
        System.out.println("PASS archived relay log discovery and read-only export");
        File dir=new File(args[0],"drives");
        DriveLog log=new DriveLog(dir);
        log.write("viewer","attached");
        log.write("note","PRIVATENOTECANARY");
        log.write("sample","1;51;14;200");
        log.write("sample","2;11;25;220");
        log.write("aux","GPS_MPH;350;21.3;0.2;5");
        log.write("aux","GPS_MPH;1350;21.9;0.1;5");
        log.write("sample","3;11;28;470");
        log.finish();
        for(int i=0;log.writing()&&i<100;i++)Thread.sleep(50);
        assert !log.writing()&&log.error.isEmpty()&&log.dropped==0;
        File f=DriveLog.sessions(dir)[0];
        assert f.getName().endsWith(log.id);
        DriveMetrics share=DriveMetrics.analyze(DriveLog.parts(f),null);
        assert share.summary().contains("PRIVATENOTECANARY");
        String publicText=share.shareOverview();
        assert publicText.contains("Peak ECU boost estimate: 14.00 psi");
        assert !publicText.contains("PRIVATENOTECANARY")&&!publicText.contains(log.id)&&!publicText.contains(f.getName());
        String report=DriveReport.generate(DriveLog.parts(f));
        assert report.contains("1 radio joins")&&report.contains("Session closed")&&report.contains("250 ms")&&report.contains("ECU boost psi")&&report.contains("14.00")&&report.contains("1.00</td><td>1000 ms");
        ByteArrayOutputStream out=new ByteArrayOutputStream();
        DriveLog.zip(f,out);
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(out.toByteArray()))){
            assert in.getNextEntry().getName().equals("Drive-review.html");
            in.closeEntry();assert in.getNextEntry().getName().equals("Telemetry.csv");
            in.closeEntry();assert in.getNextEntry().getName().equals("Summary.txt");
            in.closeEntry();assert in.getNextEntry().getName().equals("Drive-Lab.html");in.closeEntry();assert in.getNextEntry().getName().endsWith("0001.csv");in.closeEntry();
            assert in.getNextEntry()==null;
        }
        Files.write(DriveLog.parts(f)[0].toPath(),"sample,123".getBytes("UTF-8"));
        report=DriveReport.generate(DriveLog.parts(f));
        assert report.contains("Partial session")&&report.contains("1 unreadable");
        System.out.println("PASS phone journal, selected ZIP, HTML, GPS, rates and truncated drive recovery");
    }
}

