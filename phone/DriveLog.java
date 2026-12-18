package com.fortegt.obd;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;
import java.util.zip.*;
import android.os.SystemClock;

/** Private, append-only session segments. Never prune another drive automatically. */
final class DriveLog implements ScanLoop.Log {
    static final String BUDGET_LABEL="1 GiB";
    private static final long JOURNAL_BUDGET=1024L*1024*1024;
    private static final long FREE_SPACE_FLOOR=64L*1024*1024;
    final String id=UUID.randomUUID().toString();
    final long start=SystemClock.elapsedRealtime();
    private final long epoch=System.currentTimeMillis();
    private final File dir;
    private final ArrayBlockingQueue<String> rows=new ArrayBlockingQueue<>(4096);
    private final Thread thread;
    volatile int dropped,highWater;
    volatile String error="";
    volatile boolean done;
    DriveLog(File root){
        dir=new File(root,"Drive-"+epoch+"-"+id);
        thread=new Thread(this::save,"Forte drive journal");
        thread.start();
    }
    boolean writing(){return thread.isAlive();}
    File folder(){return dir;}
    void awaitClose(){
        try{thread.join(5000);}catch(InterruptedException ex){Thread.currentThread().interrupt();}
    }
    synchronized void finish(){
        if(done)return;
        write("queue_peak",Integer.toString(highWater));
        done=true;
    }
    public synchronized void write(String event,String detail){
        if(done)return;
        if(!error.isEmpty()){dropped++;return;}
        long time=SystemClock.elapsedRealtime();
        // Reserve capacity for stop, reply and cleanup evidence under storage pressure.
        if(event.equals("motion")&&rows.remainingCapacity()<128){dropped++;return;}
        if(!rows.offer(event+","+(epoch+time-start)+","+time+","+dropped+",\""+detail.replace("\"","\"\"")+"\"\n"))dropped++;
        highWater=Math.max(highWater,rows.size());
    }
    private synchronized void interruptRecording(String message){
        error=message;
        done=true;
        dropped+=rows.size();
        rows.clear();
    }
    private void storageLimit(BufferedWriter out)throws IOException{
        interruptRecording("Storage limit. Export and manage logs.");
        out.write("interrupted,"+System.currentTimeMillis()+","+SystemClock.elapsedRealtime()+","+dropped+",\"storage_limit\"\n");
        out.flush();
    }
    private void save(){
        try{
            if(!dir.mkdirs())throw new IOException();
            long remaining=JOURNAL_BUDGET-usage(dir.getParentFile());
            if(dir.getUsableSpace()<FREE_SPACE_FLOOR||remaining<=0){
                interruptRecording("Storage limit. Export and manage logs.");return;
            }
            int part=0;
            do{
                long size=0;
                remaining-=512; // header, session id, and trailer
                if(remaining<0){interruptRecording("Storage limit. Export and manage logs.");return;}
                try(BufferedWriter out=new BufferedWriter(new OutputStreamWriter(new FileOutputStream(
                    new File(dir,String.format(Locale.US,"%04d.csv",++part))),"UTF-8"))){
                    out.write("event,unix_ms,elapsed_realtime_ms,dropped,detail\n");
                    out.write("drive,"+epoch+","+start+",0,"+id+"\n");
                    out.flush();long flush=start;
                    while(!done||!rows.isEmpty()){
                        String line=rows.poll(300,TimeUnit.MILLISECONDS);
                        if(line!=null){
                            int bytes=line.getBytes("UTF-8").length;
                            if(bytes>remaining){synchronized(this){dropped++;}storageLimit(out);return;}
                            remaining-=bytes;
                            out.write(line);size+=bytes;
                        }
                        long now=SystemClock.elapsedRealtime();
                        if(now-flush>=1000){
                            out.flush();flush=SystemClock.elapsedRealtime();
                            if(flush-now>=100)write("slow_flush",(flush-now)+";"+rows.size());
                            if(dir.getUsableSpace()<FREE_SPACE_FLOOR){
                                storageLimit(out);return;
                            }
                        }
                        // Keep the reserved trailer in the current segment when there is
                        // insufficient budget to open another one.
                        if(size>=4194304){
                            if(remaining<512&&(!done||!rows.isEmpty())){storageLimit(out);return;}
                            break;
                        }
                    }
                    out.write((done&&rows.isEmpty()?"end":"segment")+","+System.currentTimeMillis()+","+SystemClock.elapsedRealtime()+","+dropped+",\n");
                }
            }while(!done||!rows.isEmpty());
        }catch(Exception ex){interruptRecording("Drive log unavailable. Check storage.");}
    }
    static File[] sessions(File root){
        File[] dirs=root.listFiles(f->f.isDirectory()&&f.getName().matches("Drive-[0-9]+-[a-f0-9-]{36}"));
        if(dirs==null)return new File[0];
        Arrays.sort(dirs,Collections.reverseOrder());
        return dirs;
    }
    static File[] parts(File dir){
        File[] fs=dir.listFiles(f->f.getName().matches("[0-9]{4}\\.csv"));
        if(fs==null)return new File[0];
        Arrays.sort(fs);return fs;
    }
    static File[] exportable(File[] candidates){
        ArrayList<File> saved=new ArrayList<>();
        for(File candidate:candidates)if(parts(candidate).length>0)saved.add(candidate);
        return saved.toArray(new File[0]);
    }
    static long usage(File root){
        long total=0;for(File d:sessions(root))for(File f:parts(d))total+=f.length();return total;
    }
    private static void dctFile(ZipOutputStream z,File[] files,String event,String name,int count,String columns)throws IOException{
        boolean open=false;
        String prefix=event+",";
        for(File f:files)try(BufferedReader rows=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){
            String line;
            while((line=rows.readLine())!=null){
                if(!line.startsWith(prefix))continue;
                String[] parts=line.split(",",5);
                try{DriveMetrics.validate(parts);}catch(RuntimeException invalid){continue;}
                if(parts.length!=5||!parts[1].matches("[0-9]+")||!parts[4].matches("\"[A-Za-z0-9./;—-]+\""))continue;
                String detail=parts[4].substring(1,parts[4].length()-1);
                int n=detail.split(";",-1).length;
                boolean legacy=event.equals("dct")&&n==6||event.equals("dct_discard")&&n==10;
                if(!legacy&&n!=count)continue;
                if(!open){
                    z.putNextEntry(new ZipEntry(name));
                    z.write(("logged_unix_ms,"+columns+"\n").getBytes("UTF-8"));
                    open=true;
                }
                z.write((parts[1]+","+detail.replace("—","").replace(';',',')+(legacy?",,":"")+"\n").getBytes("UTF-8"));
            }
        }
        if(open)z.closeEntry();
    }
    /** Stream one complete, independently readable ZIP per session. */
    static void zipAll(File[] sessions,OutputStream dest)throws IOException{
        sessions=exportable(sessions);
        if(sessions.length==0)throw new IOException("No saved drives");
        try(ZipOutputStream wrapper=new ZipOutputStream(dest)){
            wrapper.setLevel(0);
            for(File session:sessions){
                if(!session.getName().matches("Drive-[0-9]+-[a-f0-9-]{36}"))throw new IOException("Bad drive name");
                wrapper.putNextEntry(new ZipEntry(session.getName()+".zip"));
                zip(session,new OutputStream(){
                    public void write(int b)throws IOException{wrapper.write(b);}
                    public void write(byte[] b,int off,int len)throws IOException{wrapper.write(b,off,len);}
                });
                wrapper.closeEntry();
            }
        }
    }
    static void zip(File dir,OutputStream output)throws IOException {
        File[] files=parts(dir);if(files.length==0)throw new IOException();
        try(ZipOutputStream z=new ZipOutputStream(output)){
            z.putNextEntry(new ZipEntry("Drive-review.html"));
            z.write(DriveReport.generate(files).getBytes("UTF-8"));z.closeEntry();
            z.putNextEntry(new ZipEntry("Telemetry.csv"));
            DriveMetrics m=DriveMetrics.analyze(files,new BufferedWriter(new OutputStreamWriter(z,"UTF-8")));
            z.closeEntry();
            dctFile(z,files,"dct","DCT.csv",8,"sample_elapsed_ms,current,next,tcm_rpm,c1_slip_rpm,c2_slip_rpm,c1_f,c2_f");
            dctFile(z,files,"dct_raw","DCT-temperature-words.csv",3,"sample_elapsed_ms,c1_raw,c2_raw");
            dctFile(z,files,"dct_discard","DCT-discarded.csv",12,"sample_elapsed_ms,current,next,tcm_rpm,c1_slip_rpm,c2_slip_rpm,c1_f,c2_f,query_ms,cycle_ms,c1_raw,c2_raw");
            dctFile(z,files,"dct_time","DCT-timing.csv",5,"cycle_start_ms,query_ms,cycle_ms,path,valid_reply");
            dctFile(z,files,"dct_shift","DCT-shifts.csv",12,"event,previous_current,previous_next,observation_gap_ms,sample_elapsed_ms,current,next,tcm_rpm,c1_slip_rpm,c2_slip_rpm,c1_f,c2_f");
            dctFile(z,files,"dct_delta","DCT-deltas.csv",8,"sample_elapsed_ms,current,next,tcm_rpm,c1_slip_rpm,c2_slip_rpm,c1_f,c2_f");
            z.putNextEntry(new ZipEntry("Summary.txt"));
            z.write((m.summary()+"\nMeans are sample averages. ECU boost = MAP minus ambient. Measured and commanded AFR use stoich_afr. The legacy afr_at_14_7 column always assumes 14.7. Lambda is the original signal. Estimates are not dyno results. Telemetry.csv uses one row per RPM, blanks for missing data and ages in ms. Check raw files for independent rates.").getBytes("UTF-8"));z.closeEntry();
            z.putNextEntry(new ZipEntry("Drive-Lab.html"));z.write(DriveLab.HTML.getBytes("UTF-8"));z.closeEntry();
            byte[] buf=new byte[32768];
            for(File f:files){
                z.putNextEntry(new ZipEntry(dir.getName()+"/"+f.getName()));
                try(InputStream in=new FileInputStream(f)){
                    int n;while((n=in.read(buf))!=-1)z.write(buf,0,n);
                }
                z.closeEntry();
            }
        }
    }
}

