package com.fortegt.obd;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.StringWriter;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.channels.SeekableByteChannel;
import java.nio.ByteBuffer;
import java.nio.file.StandardOpenOption;
import java.util.Comparator;
import java.util.List;
import java.util.Arrays;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;

public final class Release516Check {
    private static final String HEADER="event,unix_ms,elapsed_realtime_ms,dropped,detail\n";

    private static void fixture(Path work,Path source)throws Exception{
        List<String> data=Files.readAllLines(source,StandardCharsets.UTF_8);
        StringBuilder raw=new StringBuilder(HEADER)
            .append("drive,10000,0,0,00000000-0000-0000-0000-000000000000\n")
            .append("config,10000,0,0,\"0.5.16;Mode01\"\n");
        int id=1;
        for(String line:data.subList(1,data.size())){
            String[] row=line.split(",",-1);
            long time=Long.parseLong(row[0]);
            raw.append("sample,").append(10000+time).append(',').append(time)
                .append(",0,\"").append(id++).append(";12;720;").append(time).append("\"\n");
            if(!row[1].equals("hold")){
                raw.append("sample,").append(10000+time).append(',').append(time)
                    .append(",0,\"").append(id++).append(";13;")
                    .append(row[1].equals("missing")?"NA":row[2]).append(';').append(time).append("\"\n");
            }
        }
        raw.append("end,12001,2001,0,\n");
        Path file=work.resolve("contract.csv");
        Files.write(file,raw.toString().getBytes(StandardCharsets.UTF_8));
        StringWriter csv=new StringWriter();
        DriveMetrics.analyze(new File[]{file.toFile()},csv);
        String[] lines=csv.toString().split("\n");
        assert lines.length==data.size();
        List<String> cols=Arrays.asList(lines[0].split(","));
        assert cols.contains("mph")&&cols.contains("pid_0D_age_ms");
        for(int i=1;i<lines.length;i++){
            String[] want=data.get(i).split(",",-1),got=lines[i].split(",",-1);
            String speed=got[cols.indexOf("mph")],age=got[cols.indexOf("pid_0D_age_ms")];
            assert age.equals(want[4]) : lines[i];
            assert want[3].isEmpty()?speed.isEmpty():Double.parseDouble(speed)==Double.parseDouble(want[3]) : lines[i];
        }
        String report=DriveReport.generate(new File[]{file.toFile()});
        assert report.contains("Phone build 0.5.16")&&report.contains("Session closed")&&report.contains(" · 0 dropped rows");
        assert !report.contains("Imported session")&&!report.contains("REPORT 0.5.12");
        String export=System.getenv("GT_TELEMETRY_CONTRACT_OUT");
        if(export!=null){
            Path dest=Paths.get(export);
            Files.createDirectories(dest);
            Files.write(dest.resolve("Android-Telemetry.csv"),csv.toString().getBytes(StandardCharsets.UTF_8));
            Files.write(dest.resolve("Android-Journal.csv"),raw.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static void interrupted(Path work)throws Exception{
        Path older=Files.createDirectory(work.resolve("Drive-1-00000000-0000-0000-0000-000000000000"));
        try(SeekableByteChannel file=Files.newByteChannel(older.resolve("0001.csv"),
                StandardOpenOption.CREATE_NEW,StandardOpenOption.SPARSE,StandardOpenOption.WRITE)){
            file.position(1024L*1024*1024-8192-1);
            file.write(ByteBuffer.wrap(new byte[]{0}));
        }
        DriveLog log=new DriveLog(work.toFile());
        log.write("config","0.5.16;Mode01");
        String entry=new String(new char[350]).replace('\0','x');
        for(int i=0;i<90;i++)log.write("audit",entry);
        log.finish();
        log.awaitClose();
        assert !log.writing()&&log.error.startsWith("Storage limit")&&log.dropped>0;
        File[] files=DriveLog.parts(log.folder());
        String journal=new String(Files.readAllBytes(files[files.length-1].toPath()),StandardCharsets.UTF_8);
        assert journal.contains("interrupted,")&&journal.endsWith(","+log.dropped+",\"storage_limit\"\n");
        assert !journal.contains("\nend,");
        ByteArrayOutputStream zip=new ByteArrayOutputStream();
        DriveLog.zip(log.folder(),zip);
        boolean summary=false,report=false;
        try(ZipInputStream in=new ZipInputStream(new ByteArrayInputStream(zip.toByteArray()))){
            for(ZipEntry e;(e=in.getNextEntry())!=null;){
                if(!e.getName().equals("Drive-review.html")&&!e.getName().equals("Summary.txt"))continue;
                ByteArrayOutputStream contents=new ByteArrayOutputStream();
                byte[] buffer=new byte[4096];
                for(int n;(n=in.read(buffer))!=-1;)contents.write(buffer,0,n);
                String body=contents.toString("UTF-8");
                if(e.getName().equals("Summary.txt"))summary=body.contains("Interrupted · storage limit")&&body.contains("Dropped "+log.dropped+"   ·");
                else report=body.contains("Recording interrupted · storage limit")&&body.contains(log.dropped+" dropped rows");
            }
        }
        assert summary&&report;
        String export=System.getenv("GT_TELEMETRY_CONTRACT_OUT");
        if(export!=null)Files.write(Paths.get(export).resolve("Interrupted-Journal.csv"),journal.getBytes(StandardCharsets.UTF_8));
        System.out.println("PASS storage stop persists all "+log.dropped+" dropped rows and interruption reason in journal and ZIP");
    }

    public static void main(String[] args)throws Exception{
        Path root=Files.createTempDirectory("gt-release516-");
        try{
            fixture(root,Paths.get(args.length>0?args[0]:"test/fixtures/telemetry-contract.csv"));
            earlyReport(root);
            delayedWriter(Files.createDirectory(root.resolve("delayed")));
            interrupted(root);
        }finally{
            try(Stream<Path> paths=Files.walk(root)){
                for(Path p:(Iterable<Path>)paths.sorted(Comparator.reverseOrder())::iterator)Files.delete(p);
            }
        }
        System.out.println("PASS 0.5.16 report provenance and shared telemetry contract");
    }

    private static void earlyReport(Path root)throws Exception{
        Path file=root.resolve("early-stop.csv");
        String start=HEADER+"drive,10000,0,0,00000000-0000-0000-0000-000000000000\n"
            +"app_version,10000,0,0,\"GT Performance phone 0.5.16\"\n";
        String stop="interrupted,10001,1,1,\"storage_limit\"\n";
        Files.write(file,(start+stop).getBytes(StandardCharsets.UTF_8));
        String report=DriveReport.generate(new File[]{file.toFile()});
        assert report.contains("Phone build 0.5.16")&&report.contains("Recording interrupted · storage limit");
        Files.write(file,(start+"config,10000,0,0,\"0.5.15;Mode01\"\n"+stop).getBytes(StandardCharsets.UTF_8));
        assert DriveReport.generate(new File[]{file.toFile()}).contains("Phone build 0.5.15");
        System.out.println("PASS interrupted report retains phone version before configuration is persisted");
    }

    private static void delayedWriter(Path root)throws Exception{
        CountDownLatch waiting=new CountDownLatch(1);
        CountDownLatch resume=new CountDownLatch(1);
        android.os.SystemClock.beforeRead=()->{
            if(!Thread.currentThread().getName().equals("Forte drive journal"))return;
            waiting.countDown();
            try{
                if(!resume.await(15,TimeUnit.SECONDS))throw new IllegalStateException("test did not release writer");
            }catch(InterruptedException ex){
                Thread.currentThread().interrupt();
                throw new IllegalStateException(ex);
            }
        };
        DriveLog log=new DriveLog(root.toFile());
        try{
            log.write("stop","test stop");
            log.finish();
            assert waiting.await(5,TimeUnit.SECONDS) : "journal writer did not reach the delay";
            log.awaitClose();
            assert log.writing() : "a timed join must not imply that the journal is closed";
        }finally{
            android.os.SystemClock.beforeRead=null;
            resume.countDown();
            log.awaitClose();
        }
        assert !log.writing()&&log.error.isEmpty()&&log.dropped==0;
        File[] parts=DriveLog.parts(log.folder());
        assert parts.length==1;
        String journal=new String(Files.readAllBytes(parts[0].toPath()),StandardCharsets.UTF_8);
        assert journal.contains("\nstop,")&&journal.contains("\nend,");
        System.out.println("PASS delayed journal outlives timed join and then persists stop and end");
    }
}
