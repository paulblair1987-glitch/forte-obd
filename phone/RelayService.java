package com.fortegt.obd;

import android.app.*;
import android.location.*;
import android.content.pm.ServiceInfo;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import android.bluetooth.*;
import android.content.Intent;
import android.os.Handler;
import android.os.PowerManager;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import java.io.*;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicBoolean;

/** User-started, single-radio Bluetooth relay. A Stop action closes both sockets. */
public final class RelayService extends Service {
    private static final String CHANNEL = "relay";
    private static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    static volatile String message = "Choose the LX to start a drive.";
    static volatile boolean running;
    static boolean saving(){
        DriveLog d=drive;
        return !running && d!=null && d.writing();
    }
    private final Handler main = new Handler(Looper.getMainLooper());
    private BluetoothServerSocket server;
    private BluetoothSocket lx;
    private volatile boolean stopped;
    private final Dct.Link link=new Dct.Link();
    private Thread worker;
    private volatile Thread displayWorker;
    private volatile BluetoothSocket connecting;
    static volatile ScanLoop live;
    static volatile DriveLog drive;
    static volatile SensorBus sensors;
    static volatile boolean gpsOn;
    private volatile long viewerDeadline;
    private volatile BluetoothSocket viewer;
    private LocationListener gps;
    private boolean automatic,started,dctTest;
    private int initialProfile,customMask;
    static volatile MotionLog motion;
    private volatile long deadline;
    private volatile String timeoutReason;
    static volatile boolean restartBlocked;
    private int ratio;
    private boolean showAfr;
    private PowerManager.WakeLock wake;
    private long renew;
    private void keepRecording(){
        long now=SystemClock.elapsedRealtime();
        if(now<renew)return;
        renew=now+300000L;
        try{
            if(wake==null){
                wake=getSystemService(PowerManager.class).newWakeLock(PowerManager.PARTIAL_WAKE_LOCK,"GTPerformance:Drive");
                wake.setReferenceCounted(false);
            }
            wake.acquire(600000L);
        }catch(RuntimeException ex){drive.write("power","cpu_lock_unavailable");}
    }
    private void releaseWake(){
        if(wake!=null)try{if(wake.isHeld())wake.release();}catch(RuntimeException ignored){}
        wake=null;
    }

    @Override public IBinder onBind(Intent intent) { return null; }

    @Override public int onStartCommand(Intent intent, int flags, int id) {
        if (intent == null || "stop".equals(intent.getAction())) {
            end("Relay stopped");
            return START_NOT_STICKY;
        }
        if(restartBlocked){stopSelf(id);return START_NOT_STICKY;}
        if(stopped||running){
            if(worker==null)stopSelf(id);
            return START_NOT_STICKY;
        }
        if (saving()) { message="Finishing the last log. Tap Start drive again.";stopSelf(id);return START_NOT_STICKY; }
        NotificationManager manager = getSystemService(NotificationManager.class);
        manager.createNotificationChannel(new NotificationChannel(CHANNEL, "Bluetooth relay", NotificationManager.IMPORTANCE_LOW));
        try {
            automatic=intent.getBooleanExtra("auto",false);
            manager.cancel(49);
            message = "Connecting to OBDLink LX…";
            android.content.SharedPreferences prefs=KiaLink.prefs(this);
            ratio=prefs.getInt("ratio",1470);if(!Profiles.validRatio(ratio))ratio=1470;
            showAfr=prefs.getBoolean("afr",true);
            dctTest=AutoStartPolicy.allowDct(prefs.getString("vehicle",AutoStartPolicy.GT),
                prefs.getBoolean("dct_confirmed_gt",false),intent.getBooleanExtra("dct",false));
            gpsOn=!automatic&&intent.getBooleanExtra("gps",false)&&checkSelfPermission(android.Manifest.permission.ACCESS_FINE_LOCATION)==0;
            startForeground(48, notification(),ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE|
                (gpsOn?ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION:0));
        } catch (RuntimeException e) {
            if(automatic)KiaLink.blocked(this,"Service blocked ("+e.getClass().getSimpleName()+")");
            end("Check Nearby devices permission and try again.");
            return START_NOT_STICKY;
        }
        running = true;
        drive=new DriveLog(new File(getFilesDir(),"drives"));
        drive.write("app_version","GT Performance phone 0.5.19");
        lastScreen=null;
        logScreen();
        int tag=intent.getIntExtra("tag",0);
        if(tag>=0&&tag<Profiles.TAGS.length)drive.write("tag",Profiles.TAGS[tag]);
        drive.write("fuel",Integer.toString(ratio));
        drive.write("units",showAfr?"AFR":"lambda");
        String note=Profiles.note(KiaLink.prefs(this).getString("note",""));
        if(!note.isEmpty())drive.write("note",note);
        keepRecording();
        sensors=new SensorBus(drive);
        initialProfile=intent.getIntExtra("profile",0);customMask=intent.getIntExtra("mask",15);
        motion=new MotionLog(this,drive);
        motion.start(intent.getBooleanExtra("motion",false));
        drive.write("vehicle",KiaLink.prefs(this).getString("vehicle",AutoStartPolicy.GT));
        drive.write("start_reason",automatic?"kia_link":"manual");
        drive.write("kia_link",KiaLink.prefs(this).getString("event","No prior event"));
        if(automatic)drive.write("start_trigger",String.valueOf(intent.getStringExtra("source")));
        if(gpsOn)startGps(sensors);
        arm(16000, "LX timeout. Close other scanner apps and check the LX pairing.");
        main.post(watchdog);
        final DriveLog activeDrive=drive;
        activeDrive.write("config","0.5.19;Mode01;groups="+intent.getBooleanExtra("group",true)+";gps="+gpsOn+";dct="+dctTest);
        worker=new Thread(() -> {
            try{
                if(stopped)return;
                scan(intent.getStringExtra("scanner"),intent.getStringExtra("radio"),
                     intent.getBooleanExtra("group",true),activeDrive);
            }finally{main.post(()->end("Relay ended"));}
        },"Forte Bluetooth relay");
        worker.start();
        return START_NOT_STICKY;
    }

    private Notification notification() {
        PendingIntent open = PendingIntent.getActivity(this, 0, new Intent(this, RelayActivity.class), PendingIntent.FLAG_IMMUTABLE);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, RelayService.class).setAction("stop"), PendingIntent.FLAG_IMMUTABLE);
        return new Notification.Builder(this, CHANNEL).setContentTitle("GT Performance")
                .setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentText(message).setContentIntent(open).setOngoing(true).setOnlyAlertOnce(true)
                .addAction(new Notification.Action.Builder(null, "Stop", stop).build()).build();
    }

    private void update(String text) {
        main.post(() -> {
            if (stopped) return;
            message = text;
            getSystemService(NotificationManager.class).notify(48, notification());
        });
    }

    private void arm(int ms, String reason) {
        timeoutReason = reason;
        deadline = SystemClock.elapsedRealtime() + ms;
    }

    private Boolean lastScreen;
    private volatile String pending="startup";
    private void logScreen(){
        PowerManager pm=getSystemService(PowerManager.class);
        DriveLog d=drive;
        if(pm==null||d==null)return;
        boolean on=pm.isInteractive();
        if(lastScreen==null||on!=lastScreen){
            d.write("screen",on?"interactive":"off");
            lastScreen=on;
        }
    }
    private final Runnable watchdog = new Runnable() {
        @Override public void run() {
            if (stopped) return;
            keepRecording();
            BluetoothSocket v=viewer;
            if(v!=null&&SystemClock.elapsedRealtime()>=viewerDeadline)close(v);
            logScreen();
            if (SystemClock.elapsedRealtime() >= deadline) {
                if(drive!=null)drive.write("watchdog",pending+";"+timeoutReason);
                end(timeoutReason);
            }
            else main.postDelayed(this, 1000);
        }
    };

    private void startGps(SensorBus target){
        try{
            LocationManager manager=getSystemService(LocationManager.class);
            if(!manager.isProviderEnabled(LocationManager.GPS_PROVIDER)){gpsOn=false;return;}
            gps=fix->{
                if(!fix.isMock()&&drive!=null&&sensors==target)drive.write("gps_quality",fix.getElapsedRealtimeNanos()+";"+(fix.hasAccuracy()?fix.getAccuracy():"NA")+";NA;NA");
                if(fix.hasSpeed()&&!fix.isMock())target.accept(SensorBus.Channel.GPS_MPH,
                    fix.getElapsedRealtimeNanos()/1000000,SystemClock.elapsedRealtime(),
                    fix.getSpeed()*2.23693629,fix.hasSpeedAccuracy()?fix.getSpeedAccuracyMetersPerSecond()*2.23693629:-1);
            };
            manager.requestLocationUpdates(LocationManager.GPS_PROVIDER,200,0,gps,Looper.getMainLooper());
        }catch(RuntimeException ex){gpsOn=false;}
    }
    private ScanLoop initialize(Obd.Adapter wire,DriveLog log)throws IOException,InterruptedException {
        for(int retry=0;!stopped;retry++){
            try{return new ScanLoop(wire,SystemClock::elapsedRealtime,log,this::update,new Telemetry(),log.id);}
            catch(IOException ex){
                // Retry only after a completed initialization exchange with no ECU bitmap.
                if(stopped||retry>=(automatic?2:1)||!Obd.NO_ECU.equals(ex.getMessage()))throw ex;
                int delay=AutoStartPolicy.delay(retry+1);
                pending="waiting_for_ignition";
                arm(delay+3000,"Ignition wait stalled");
                log.write("retry","ignition;"+(retry+1)+";delay_ms="+delay);
                update("Waiting for ignition · retrying ECU scan");
                for(int left=delay;!stopped&&left>0;left-=100)Thread.sleep(100);
            }
        }
        throw new IOException("Drive stopped");
    }
    private void scan(String scanner,String kia,boolean grouped,DriveLog log){
        String result="LX disconnected. Close other scan apps and check ignition.";
        String stage="pairing";
        try{
            BluetoothAdapter adapter=getSystemService(BluetoothManager.class).getAdapter();
            BluetoothDevice device=adapter.getRemoteDevice(scanner);
            if(device.getBondState()!=BluetoothDevice.BOND_BONDED||device.getName()==null||
              !device.getName().toUpperCase(Locale.US).contains("OBDLINK LX"))throw new IOException();
            BluetoothSocket sock=null;
            int tries=AutoStartPolicy.attempts(automatic);
            ScanLoop initialized=null;
            for(int i=0;i<tries;i++){
                if(stopped)return;
                if(i>0){
                    int delay=AutoStartPolicy.delay(i);
                    arm(delay+5000,"LX retry cancelled");
                    log.write("retry","lx_connect;"+(i+1)+";delay_ms="+delay);
                    update("Waiting for LX · attempt "+(i+1)+" of "+tries);
                    Thread.sleep(delay);
                    if(stopped)return;
                }
                arm(16000,"LX connection timed out. Check scanner power and pairing.");
                stage="rfcomm_connect";
                try{
                    sock=device.createRfcommSocketToServiceRecord(SPP);
                    synchronized(this){if(stopped){close(sock);return;}lx=sock;}
                    // Close just this pending socket before the outer watchdog expires.
                    final BluetoothSocket pending=sock;
                    connecting=pending;
                    Runnable limit=()->{if(connecting==pending)close(pending);};
                    main.postDelayed(limit,i+1==tries?11500:5500);
                    try{sock.connect();}
                    finally{connecting=null;main.removeCallbacks(limit);}
                    log.write("lx_connected","attempt="+(i+1));
                }catch(IOException failed){
                    close(sock);
                    if(stopped)return;
                    log.write("lx_start_failure","rfcomm_connect;attempt="+(i+1));
                    if(i+1==tries)throw failed;
                    continue;
                }
            final BluetoothSocket startupSocket=sock;
            stage="adapter_setup";
            final boolean[] firstSetup={true};
            final boolean[] canRetry={false};
            update("LX connected · checking engine data…");
            InputStream input=new BufferedInputStream(sock.getInputStream());
            OutputStream output=sock.getOutputStream();
            Obd.Adapter wire=(cmd,ms)->{
                boolean restoring=dctTest&&link.restore(cmd);
                if((stopped&&!restoring)||!(Obd.allowed(cmd)||(dctTest&&(Dct.permits(cmd)||ScanLoop.BUNDLE.equals(cmd)))||Profiles.command(cmd)||"010C0B".equals(cmd)||"010D1162".equals(cmd)||"01060745".equals(cmd)||"014423".equals(cmd)||"010D110E".equals(cmd)))throw new IOException();
                if(dctTest)synchronized(this){link.begin(cmd,stopped);}
                boolean tcm=dctTest&&Dct.permits(cmd);
                arm(tcm&&(Dct.READ.equals(cmd)||Dct.SHORT.equals(cmd))?6000:ms,tcm?"TCM response timed out. Ended drive.":"LX response timeout. Check ignition.");
                try{
                pending=cmd;
                boolean first=firstSetup[0]&&"ATE0".equals(cmd);
                firstSetup[0]=false;
                canRetry[0]=first;
                final java.util.concurrent.atomic.AtomicBoolean prompt=new java.util.concurrent.atomic.AtomicBoolean();
                Runnable cancelSetup=()->{if(prompt.compareAndSet(false,true))close(startupSocket);};
                if(first){
                    arm(ms+3000,"LX initialization stalled");
                    main.postDelayed(cancelSetup,ms);
                }
                String reply;
                long start=SystemClock.elapsedRealtimeNanos();
                try{
                output.write((cmd+"\r").getBytes(StandardCharsets.US_ASCII));output.flush();
                reply=BluetoothFrame.readFrame(input,'>',4095);
                if(first&&!prompt.compareAndSet(false,true))throw new IOException("LX setup timeout");
                }finally{if(first)main.removeCallbacks(cancelSetup);}
                canRetry[0]=false;
                long end=SystemClock.elapsedRealtimeNanos();
                pending="poll";
                if(end-start>=350000000L)log.write("slow_request",cmd+";"+((end-start)/1000000L));
                log.write("reply",cmd+";"+start+";"+end+";"+reply.toUpperCase(Locale.US)
                    .replace('\r','|').replace('\n','|').replaceAll("[^A-Z0-9 .|:?]","_"));
                if(dctTest)link.complete(cmd,reply);
                if(end-start>ms*1000000L){
                    // A complete prompt can be restored. Never continue on a partial reply.
                    if(tcm&&(Dct.READ.equals(cmd)||Dct.SHORT.equals(cmd))){
                        log.write("dct_timeout","complete_prompt");
                        reply="NO DATA";
                    }else throw new IOException(tcm?"TCM setup timeout":"LX response timeout");
                }
                arm(5000,"Polling stalled");
                return reply;
                }catch(IOException|RuntimeException error){link.lost();throw error;}
            };
            try{initialized=initialize(wire,log);break;}
            catch(IOException err){
                if(!stopped)log.write("lx_start_failure","adapter_setup;attempt="+(i+1)+";last="+pending);
                if(!canRetry[0]||stopped||i+1==tries||link.incomplete())throw err;
                // Never reuse a connection after a lost prompt. No ECU request has been sent.
                close(startupSocket);log.write("startup_retry","ATE0;new_socket");
            }
            }
            if(stopped||initialized==null)return;
            final ScanLoop loop=initialized;
            log.write("supported",loop.data.bitmap());
            loop.data.ratio=ratio;loop.data.showAfr=showAfr;
            loop.custom=customMask;loop.select(initialProfile);
            stage="initial_poll";
            loop.prime(grouped);
            if(dctTest)loop.startDct(grouped,automatic);
            synchronized(this){if(stopped)return;live=loop;}
            main.post(()->{
                if(stopped)return;
                started=true;
                if(automatic)KiaLink.note(this,"Auto-start connected to LX");
            });
            if(kia!=null&&!kia.isEmpty()&&!kia.equals(scanner))
            {
                update("Live · preparing Kia display…");
                displayWorker=new Thread(()->listen(adapter,kia,loop,log),"Forte display");
                displayWorker.start();
            }else update("Live · Phone only");
            stage="live_poll";
            while(!stopped){long wait=loop.step();if(wait>0)Thread.sleep(wait);}
        }catch(Exception e){
            if(!stopped)log.write("lx_session_failure",stage+";"+e.getClass().getSimpleName());
            if(link.incomplete())result="TCM link interrupted. Check LX before restarting.";
            else if(e instanceof IOException&&e.getMessage()!=null&&
             (e.getMessage().endsWith("timeout")||e.getMessage().startsWith("DCT restore")||e.getMessage().startsWith("Engine stopped")||e.getMessage().startsWith("No ")||e.getMessage().startsWith("Adapter rejected")))result=e.getMessage();
            String reason=result;main.post(()->end(reason));
        }finally{
            if(stopped)close(lx);
        }
    }
    private void listen(BluetoothAdapter a,String address,ScanLoop loop,DriveLog log){
        try(BluetoothServerSocket listener=a.listenUsingRfcommWithServiceRecord("Forte Drive v3",DriveStream.ID)){
            BluetoothDevice kia=a.getRemoteDevice(address);
            synchronized(this){if(stopped)return;server=listener;}
            while(!stopped){
                log.write("relay_ready","listening");
                update(automatic?"Ready · Tap RELAY · Auto, engine only":"Ready · Tap RELAY on the Kia");
                try(BluetoothSocket client=listener.accept()){
                    if(!kia.equals(client.getRemoteDevice())||kia.getBondState()!=BluetoothDevice.BOND_BONDED)continue;
                    synchronized(this){
                        if(stopped)return;
                        viewerDeadline=SystemClock.elapsedRealtime()+6000;
                        viewer=client;
                    }
                    try{
                        DataInputStream in=new DataInputStream(new BufferedInputStream(client.getInputStream()));
                        DataOutputStream out=new DataOutputStream(new BufferedOutputStream(client.getOutputStream()));
                        loop.stream.header(out);out.flush();
                        int packet=0;
                        while(!stopped){
                            if(in.readInt()!=++packet)break;
                            int preset=in.readUnsignedByte()-1;
                            if(preset!=-1){
                                if(!Profiles.valid(preset))break;
                                loop.data.requested.set(preset);
                            }
                            if(packet==1){update(automatic?"Live · Kia linked · Auto, engine only":"Live · Kia linked");log.write("viewer","attached");}
                            viewerDeadline=SystemClock.elapsedRealtime()+6000;
                            out.write(loop.stream.snapshot(SystemClock.elapsedRealtime(),packet));out.flush();
                            if(packet%10==1)log.write("send",packet+";"+loop.stream.sequence());
                        }
                    }catch(IOException lost){ /* accept another viewer without closing LX */ }
                    finally{viewer=null;log.write("viewer","left");}
                }
            }
        }catch(Exception error){update("Live · Phone only. Radio listener unavailable.");}
    }

    private synchronized void end(String why) {
        if (stopped) return;
        if(worker==null){
            if(!running)message=why;
            stopSelf();
            return;
        }
        if(automatic&&running&&!started&&!why.equals("Relay stopped"))KiaLink.blocked(this,"LX start failed. "+why);
        stopped = true;
        main.removeCallbacks(watchdog);
        if(motion!=null){motion.close();motion=null;}
        if(gps!=null)try{getSystemService(LocationManager.class).removeUpdates(gps);}catch(RuntimeException ignored){}
        gpsOn=false;
        live=null;sensors=null;
        message="Finishing drive · waiting for LX and log";
        final DriveLog log=drive;
        if(log!=null)log.write("stop_requested",why);
        final long until=SystemClock.elapsedRealtime()+28000;
        final AtomicBoolean awaitingBluetooth=new AtomicBoolean(true);
        Runnable stuck=()->{
            if(!running||drive!=log||!awaitingBluetooth.compareAndSet(true,false))return;
            restartBlocked=true;
            message="Bluetooth cleanup unconfirmed. Reset LX and force stop GT Performance before restarting.";
            if(log!=null){log.write("stop","cleanup_unconfirmed");log.finish();}
            releaseWake();
            running=false;
            stopForeground(STOP_FOREGROUND_REMOVE);
            stopSelf();
        };
        main.postDelayed(stuck,30000);
        new Thread(()->{
            close(viewer);close(server);
            // Stop ordinary reads immediately. Let an active TCM transaction restore
            // its defaults, with one bounded grace period, off the main thread.
            if(link.changing&&!link.uncertain)waitFor(worker,4200);
            if(worker.isAlive()&&link.changing)link.lost();
            close(lx);
            worker.interrupt();
            // Fail closed if Android has not returned from Bluetooth I/O.
            waitFor(worker,2500);
            if(worker.isAlive())message="Finishing drive · Bluetooth still busy. Check LX.";
            if(!finishedBy(worker,until)){main.post(stuck);return;}
            Thread display=displayWorker;
            if(display!=null){
                waitFor(display,1500);
                if(display.isAlive())message="Finishing drive · Kia link still closing.";
                if(!finishedBy(display,until)){main.post(stuck);return;}
            }
            // Once the Bluetooth workers have exited, slow journal I/O cannot trigger a Bluetooth timeout.
            if(!awaitingBluetooth.compareAndSet(true,false))return;
            boolean incomplete=link.incomplete();
            String result=incomplete?"TCM cleanup unconfirmed. Reset LX before restarting.":why;
            if(log!=null){
                if(dctTest)log.write("dct_cleanup",incomplete?"unconfirmed":"no_pending_restore");
                log.write("stop",result);
                log.finish();
                log.awaitClose();
            }
            main.post(()->{
                main.removeCallbacks(stuck);
                if(restartBlocked||drive!=log)return;
                releaseWake();
                message=result;
                running=false;
                stopForeground(STOP_FOREGROUND_REMOVE);
                stopSelf();
            });
        },"Forte finish drive").start();
    }
    private static boolean finishedBy(Thread thread,long until){
        long left=until-SystemClock.elapsedRealtime();
        if(thread.isAlive()&&left>0)waitFor(thread,left);
        return !thread.isAlive();
    }
    private static void waitFor(Thread thread,long ms){
        try{thread.join(ms);}catch(InterruptedException ignored){}
    }

    private static void close(Closeable resource) {
        if (resource == null) return;
        try { resource.close(); } catch (IOException ignored) { }
    }

    @Override public void onDestroy() {
        end("Relay stopped");
        releaseWake();
        super.onDestroy();
    }
}
