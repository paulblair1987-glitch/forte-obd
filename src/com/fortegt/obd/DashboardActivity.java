package com.fortegt.obd;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothA2dp;
import android.bluetooth.BluetoothProfile;
import android.bluetooth.BluetoothDevice;
import android.content.*;
import android.content.pm.ActivityInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.*;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class DashboardActivity extends Activity {
    private static final int PERMISSIONS=1,ENABLE_BT=2,EXPORT=3;
    private final Handler handler=new Handler();
    private final Map<String,BluetoothDevice> devices=new LinkedHashMap<>();
    private final ArrayDeque<String> discoveryEvents = new ArrayDeque<>();
    private BluetoothAdapter bluetooth; private BluetoothDevice lastDevice;
    private BluetoothAttempt attempt;
    private DiscoveryDrain discoveryDrain;
    private Button inspect, exportButton;
    private BluetoothAttempt.Method method = BluetoothAttempt.Method.EXPLICIT;
    private boolean showSystemBars, closingSerial;
    private int settleMs = 350;
    private AlertDialog picker; private ArrayAdapter<String> rows;
    private SerialSession session; private CsvLog log; private File exportFile; private CsvLog exportLog;
    private final ExecutorService fileWork=Executors.newSingleThreadExecutor();
    private final ArrayDeque<PerformanceLog.Frame> timeline=new ArrayDeque<>();
    private final ArrayDeque<PerformanceLog.Frame> demoTimeline=LoggerLayout.demo(120000);
    private PerformanceLog recorder;
    private PerformanceLog.History review;
    private File reviewFile;
    private long reviewEnd;
    private boolean logger;
    private int channels=PerformanceLog.DEFAULT_CHANNELS, range=60, cap=64;
    private final Generation generation=new Generation(); private boolean foreground,setup,demo,destroyed;
    private Telemetry data=new Telemetry(); private double weight=Telemetry.DEFAULT_WEIGHT; private int style=DashboardStyle.DEFAULT;
    private String status="OFFLINE | Select Setup to connect";
    private DashboardView dash; private TextView diagnostics,headline; private Button connect,reconnect;
    private final Runnable tick=new Runnable(){public void run(){if(!foreground||destroyed)return;sample();refresh();handler.postDelayed(this,200);}};
    private final BroadcastReceiver events = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            if (BluetoothAdapter.ACTION_DISCOVERY_STARTED.equals(action)) {
                discoveryEvent("ACTION_DISCOVERY_STARTED");
                return;
            }
            if (BluetoothAdapter.ACTION_DISCOVERY_FINISHED.equals(action)) {
                discoveryEvent("ACTION_DISCOVERY_FINISHED");
                if (discoveryDrain != null && attempt != null && attempt.phase() == BluetoothAttempt.Phase.NEW)
                    discoveryDrain.discoveryFinished();
                if (picker != null && picker.isShowing()) {
                    setStatus("SCAN COMPLETE | Select adapter");
                    refreshPicker();
                }
                return;
            }
            if (BluetoothAdapter.ACTION_STATE_CHANGED.equals(action)) {
                discoveryEvent("ACTION_STATE_CHANGED state=" + intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1));
                return;
            }
            BluetoothDevice device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if (device == null) return;
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                discoveryEvent("ACTION_FOUND " + BluetoothAttempt.family(device) + " / " + describeDevice(device));
                if (picker != null && picker.isShowing() && !method.pairedOnly()) {
                    devices.put(device.getAddress(), device);
                    refreshPicker();
                }
            }
            BluetoothAttempt current = attempt;
            if (current == null || !current.device.equals(device) || current.phase() == BluetoothAttempt.Phase.DONE) return;
            if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action)) {
                current.observe("selected_A2DP", intent.getIntExtra(BluetoothProfile.EXTRA_PREVIOUS_STATE, -1)
                        + " -> " + intent.getIntExtra(BluetoothProfile.EXTRA_STATE, -1));
                return;
            }
            if (BluetoothDevice.ACTION_ACL_DISCONNECT_REQUESTED.equals(action)) {
                current.observe("ACTION_ACL_DISCONNECT_REQUESTED", "Selected adapter");
                return;
            }
            if (BluetoothDevice.ACTION_UUID.equals(action)) {
                current.uuids(device, intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID));
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                current.bondChanged(device, intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1),
                        intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1), intent.hasExtra(BluetoothAttempt.REASON),
                        intent.getIntExtra(BluetoothAttempt.REASON, -1), Build.VERSION.SDK_INT == 19);
            } else if (BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action)) {
                int variant = intent.getIntExtra(BluetoothAttempt.PAIRING_VARIANT, -1);
                current.observe("ACTION_PAIRING_REQUEST", "variant=" + variant + " / windowFocus=" + hasWindowFocus());
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                current.observe("ACTION_ACL_CONNECTED", "Selected adapter");
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                current.observe("ACTION_ACL_DISCONNECTED", "Selected adapter");
            } else return;
            advance(current);
        }
    };

    private void discoveryEvent(String event) {
        if (attempt != null && attempt.phase() != BluetoothAttempt.Phase.DONE) attempt.observe("discovery_event", event);
        else {
            if (discoveryEvents.size() >= 24) discoveryEvents.removeFirst();
            discoveryEvents.addLast(SystemClock.elapsedRealtime() + " ms " + event);
        }
    }
    @Override protected void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_FULLSCREEN);immersive();
        bluetooth=BluetoothAdapter.getDefaultAdapter();SharedPreferences prefs=getPreferences(MODE_PRIVATE);weight=prefs.getFloat("weight",(float)Telemetry.DEFAULT_WEIGHT);style=DashboardStyle.clamp(prefs.getInt("style",DashboardStyle.DEFAULT));data.weight(weight);
        channels=prefs.getInt("channels",PerformanceLog.DEFAULT_CHANNELS);cap=prefs.getInt("cap",64);
        IntentFilter filter = new IntentFilter();
        for (String action : new String[]{BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothDevice.ACTION_PAIRING_REQUEST, BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_UUID,
                BluetoothDevice.ACTION_ACL_DISCONNECT_REQUESTED, BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED,
                BluetoothAdapter.ACTION_DISCOVERY_STARTED, BluetoothAdapter.ACTION_DISCOVERY_FINISHED,
                BluetoothAdapter.ACTION_STATE_CHANGED}) filter.addAction(action);
        registerReceiver(events,filter);showDashboard();}
    private void immersive() {
        if (showSystemBars) {
            getWindow().clearFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_VISIBLE);
        } else {
            getWindow().addFlags(WindowManager.LayoutParams.FLAG_FULLSCREEN);
            getWindow().getDecorView().setSystemUiVisibility(View.SYSTEM_UI_FLAG_FULLSCREEN | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION |
                    View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN |
                    View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION | View.SYSTEM_UI_FLAG_LAYOUT_STABLE);
        }
    }
    private void activityEvent(String event) { if (attempt != null) attempt.observe("activity", event); }
    @Override public void onWindowFocusChanged(boolean focus){super.onWindowFocusChanged(focus);activityEvent("Window focus="+focus);if(focus)immersive();}
    @Override protected void onStart(){super.onStart();foreground=true;activityEvent("Started");handler.post(tick);}
    @Override protected void onPause(){activityEvent("Paused");super.onPause();}
    @Override protected void onResume(){super.onResume();activityEvent("Resumed");}
    @Override protected void onStop(){
        foreground=false;activityEvent("Stopped");handler.removeCallbacks(tick);stopRecording("app_left");
        // Only the explicitly armed, time-limited test may read OBD behind Kia settings.
        if (!(attempt != null && attempt.parkedActive()) &&
                ((session!=null && !attempt.socketOnly()) || (attempt!=null &&
                (attempt.phase()==BluetoothAttempt.Phase.INSPECT || attempt.phase()==BluetoothAttempt.Phase.NEW))))
            disconnect("OFFLINE | Dashboard left. Reconnect manually");
        if(picker!=null)picker.dismiss();super.onStop();
    }
    @Override protected void onDestroy(){destroyed=true;handler.removeCallbacksAndMessages(null);if(picker!=null)picker.dismiss();disconnect(null);fileWork.shutdown();unregisterReceiver(events);super.onDestroy();}
    @Override public void onBackPressed(){if(logger&&review!=null){review=null;reviewFile=null;refresh();}else if(setup||logger)showDashboard();else super.onBackPressed();}
    private void showDashboard(){showCockpit(false);}
    private void showLogger(){review=null;reviewFile=null;showCockpit(true);}
    private void showCockpit(boolean logging){logger=logging;setup=false;diagnostics=null;headline=null;connect=null;reconnect=null;dash=new DashboardView();setContentView(dash);immersive();refresh();}
    private void toggleDemo(){if(demo){demo=false;setStatus("OFFLINE | Demo ended; connect in Setup");}else{disconnect(null);demo=true;setStatus("DEMO | No adapter connection");}refresh();}
    private class DashboardView extends View implements NeonLayout.Draw{
        private Canvas canvas;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private float scale,ox,oy;
        DashboardView(){super(DashboardActivity.this);setContentDescription(logger?"Performance logger. Controls along the bottom.":"Neon Drive GT dashboard. Top right: Logger, Demo and Setup.");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);canvas=c;c.drawColor(NeonLayout.BG);scale=Math.min(getWidth()/1920f,getHeight()/720f);ox=(getWidth()-1920*scale)/2;oy=(getHeight()-720*scale)/2;c.save();c.translate(ox,oy);c.scale(scale,scale);long now=SystemClock.elapsedRealtime();
            if(logger)drawLogger(this,now);
            else {NeonLayout.render(this,demo?Telemetry.demo(now):data,now,status,demo,style);if(recording())NeonLayout.txt(this,"● REC  "+PerformanceLog.duration(now-recorder.start),1120,88,19,NeonLayout.RED,true);}
            c.restore();}
        public void rect(float x,float y,float w,float h,float r,int color){p.setColor(color);p.setStyle(Paint.Style.FILL);canvas.drawRoundRect(new RectF(x,y,x+w,y+h),r,r,p);}
        public void line(float x,float y,float xx,float yy,float width,int color){p.setColor(color);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);canvas.drawLine(x,y,xx,yy,p);}
        public void text(String s,float x,float y,float size,int color,boolean bold,int align){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));p.setTextAlign(align==1?Paint.Align.CENTER:align==2?Paint.Align.RIGHT:Paint.Align.LEFT);canvas.drawText(s,x,y,p);}
        @Override public boolean onTouchEvent(android.view.MotionEvent e){if(e.getAction()==MotionEvent.ACTION_UP&&scale>0){float x=(e.getX()-ox)/scale,y=(e.getY()-oy)/scale;
            if(logger){if(y>=622&&y<=710&&x>=LoggerLayout.BUTTON_X){int action=(int)(x-LoggerLayout.BUTTON_X)/LoggerLayout.BUTTON_STEP;loggerAction(action);performClick();}}
            else if(y>=15&&y<=95&&x>=1320&&x<1500){showLogger();performClick();}
            else if(y>=15&&y<=95&&x>=1500&&x<1680){toggleDemo();performClick();}else if(y>=15&&y<=95&&x>=1680&&x<=1900){showSetup();performClick();}}return true;}
        @Override public boolean performClick(){super.performClick();return true;}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(LinearLayout row,String s,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(v->action.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;}
    private void showSetup(){setup=true;logger=false;dash=null;LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(NeonLayout.BG);
        root.addView(label("FORTE OBD  0.4.4  /  SETUP & DIAGNOSTICS",20,NeonLayout.CYAN));headline=label(status,16,NeonLayout.WHITE);root.addView(headline);
        LinearLayout controls = new LinearLayout(this);
        root.addView(controls);
        button(controls, "Dashboard", this::showDashboard);
        connect = button(controls, "Connect", () -> {
            if (session != null || waiting()) disconnect("OFFLINE | Cancelled / disconnected");
            else chooseAdapter(BluetoothAttempt.Method.EXPLICIT);
        });
        reconnect = button(controls, "Reconnect", () -> {
            if (!btPerm()) return;
            if (lastDevice != null && bluetooth != null && bluetooth.isEnabled() &&
                    lastDevice.getBondState() == BluetoothDevice.BOND_BONDED) {
                selectDevice(lastDevice, BluetoothAttempt.Method.BONDED);
            } else chooseAdapter(BluetoothAttempt.Method.EXPLICIT);
        });
        inspect = button(controls, "BT Tests", this::showBluetoothTests);
        exportButton = button(controls, "Export CSV", this::exportCsv);
        button(controls, "Weight", this::editWeight);
        button(controls, "Style", this::chooseStyle);
        ScrollView sc=new ScrollView(this);diagnostics=label("",14,NeonLayout.WHITE);diagnostics.setTypeface(Typeface.MONOSPACE);sc.addView(diagnostics);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);refresh();}
    private void refresh(){long now=SystemClock.elapsedRealtime();if(dash!=null)dash.invalidate();if(headline!=null){headline.setText(demo?"DEMO | Simulated; no live log":status+(recording()?"  •  REC":""));boolean busy = session != null || waiting();
        connect.setText(busy ? "Disconnect / cancel" : "Connect");
        reconnect.setEnabled(!busy);
        inspect.setEnabled(!busy);
        exportButton.setEnabled(!waiting() && !demo);
        Telemetry t=demo?Telemetry.demo(now):data;
        StringBuilder s=new StringBuilder();
        if (attempt != null) {
            s.append(demo ? "PREVIOUS BLUETOOTH ATTEMPT  /  " : "BLUETOOTH  /  ").append(attempt.summary()).append("\n");
        } else s.append("Connect pairs the adapter. BT Tests has individual Bluetooth checks.\n");
        s.append(demo ? "Simulated inputs: " : "Fresh inputs: ").append(t.freshInputs(now)).append("\n");
        s.append("PID support bitmaps: ").append(t.bitmap()).append("\n");s.append("PID  CHANNEL              VALUE | VALIDITY | AGE | SESSION RATE\n").append(t.summary(now));s.append("\nAdvertised PIDs: ");if(t.scanned()){for(int p=1;p<256;p++)if(t.supports(p))s.append(String.format(Locale.US,"%02X ",p));}else s.append("Not scanned");
        s.append("\n\nA4 gear status code: ").append(t.actualGear(now)==null?"-":t.actualGear(now)).append("\nGear: ").append(t.gear(now)==null?"-":t.gear(now)).append(" / ").append(t.gearLabel());s.append(String.format(Locale.US,"\nWheel HP model: %.0f lb | flat road | Crr .012 | CdA .68 m² | air 1.225 kg/m³\n",weight));s.append("Rate = successful samples / elapsed sample span; no radio rate assumed.\n");if(attempt!=null) s.append("\nBluetooth services seen in this attempt (may be cached):").append(attempt.serviceList());
        else s.append("CSV: Export can find the latest saved file.");
        if (attempt != null) s.append("\n\nRecent Bluetooth events\n").append(attempt.recentEvents());
        diagnostics.setText(s.toString());}}
    private void setStatus(String s){status=s;refresh();}
    private File performanceDir(){return new File(getFilesDir(),"performance");}
    private boolean recording(){return recorder!=null&&recorder.active();}
    private void stopRecording(String reason){if(recording())recorder.stop(reason);}
    private void notice(String message){if(!destroyed)Toast.makeText(this,message,Toast.LENGTH_LONG).show();}
    private void sample(){
        if(session==null||demo)return;
        PerformanceLog.Frame frame=PerformanceLog.capture(data,SystemClock.elapsedRealtime());
        PerformanceLog.append(timeline,frame);
        if(recording())recorder.record(frame,System.currentTimeMillis());
    }
    private void drawLogger(NeonLayout.Draw draw,long now){
        if(review!=null){
            LoggerLayout.render(draw,style,false,true,false,review.name+"   ·   "+review.utc,
                    review.count+" samples   ·   "+PerformanceLog.duration(review.duration)+"   ·   "+review.state.replace('_',' ')
                    +"   ·   "+review.dropped+" dropped   ·   Window ends at "+PerformanceLog.duration(reviewEnd),
                    reviewEnd,range,review.channels,review.frames);
            return;
        }
        String detail=demo?"Simulated telemetry. Recording is disabled.":status;
        String rate=String.format(Locale.US,"ECU rates: RPM %.2f Hz   Speed %.2f Hz   MAP %.2f Hz",data.hz(Telemetry.RPM),data.hz(Telemetry.SPEED),data.hz(Telemetry.MAP));
        if(recorder!=null&&!demo){
            long duration=recording()?now-recorder.start:recorder.elapsed();
            String mode=recording()?"Recording":!recorder.finished()?"Saving":recorder.reason().replace('_',' ');
            detail=recorder.name+"   ·   "+mode+"   ·   "+PerformanceLog.duration(duration)+"   ·   "+recorder.count()+" saved   ·   "+recorder.dropped()+" dropped   ·   "+recorder.interval+" ms";
            if(!recorder.error().isEmpty())rate=recorder.error();
        }
        LoggerLayout.render(draw,style,demo,false,recording(),detail,demo?"Sample window includes a simulated signal dropout":rate,
                demo?120000:now,range,channels,demo?demoTimeline:timeline);
    }
    private void loggerAction(int action){
        if(action==3){range=range==15?60:range==60?120:15;refresh();return;}
        if(demo&&(action==1||action==4||action==5))return;
        if(review!=null){
            switch(action){
                case 0:showHistory();break;
                case 1:loadReview(reviewFile,Math.max(range*1000L,reviewEnd-range*1000L));break;
                case 2:loadReview(reviewFile,Math.min(review.duration,reviewEnd+range*1000L));break;
                case 4:showSummary();break;
                case 5:requestExport(reviewFile,null);break;
                case 6:deleteReview();break;
                default:break;
            }
            return;
        }
        switch(action){
            case 0:showDashboard();break;
            case 1:if(recording())stopRecording("user_stop");else startRecording();break;
            case 2:selectChannels();break;
            case 4:showHistory();break;
            case 5:chooseStorage();break;
            default:break;
        }
        refresh();
    }
    private boolean canRecord(){
        long now=SystemClock.elapsedRealtime();
        return !demo&&session!=null&&status.startsWith("LIVE")&&(data.get(Telemetry.RPM,now)!=null
                ||data.get(Telemetry.SPEED,now)!=null||data.get(Telemetry.MAP,now)!=null);
    }
    private void startRecording(){
        if(!canRecord()){notice("Connect an adapter and wait for live ECU readings first");return;}
        if(recorder!=null&&!recorder.finished()){notice("Wait for the previous session to finish saving");return;}
        EditText input=new EditText(this);
        input.setSingleLine();
        input.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(40)});
        input.setHint("Session name (optional)");
        Spinner interval=new Spinner(this);
        ArrayAdapter<String> options=new ArrayAdapter<>(this,android.R.layout.simple_spinner_item,
                new String[]{"Snapshot interval: 200 ms", "Snapshot interval: 400 ms"});
        options.setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item);
        interval.setAdapter(options);
        LinearLayout fields=new LinearLayout(this);
        fields.setOrientation(LinearLayout.VERTICAL);
        fields.setPadding(dp(12),0,dp(12),0);
        fields.addView(input);
        fields.addView(interval);
        new AlertDialog.Builder(this).setTitle("Record performance session").setView(fields)
                .setNegativeButton("Cancel",null).setPositiveButton("Start",(d,w)->{
                    if(!canRecord()){notice("Live data is unavailable");return;}
                    if(recorder!=null&&!recorder.finished())return;
                    String name=input.getText().toString().replaceAll("[\\p{Cntrl}]"," ").trim();
                    if(name.isEmpty())name="Forte GT session";
                    recorder=new PerformanceLog(performanceDir(),name,SystemClock.elapsedRealtime(),System.currentTimeMillis(),channels,cap,
                            interval.getSelectedItemPosition()==1?400:200);
                    refresh();
                }).show();
    }
    private void selectChannels(){
        boolean[] selected=new boolean[PerformanceLog.KEYS.length];
        for(int i=0;i<selected.length;i++)selected[i]=(channels&(1<<i))!=0;
        new AlertDialog.Builder(this).setTitle("Graph channels (choose up to three)")
                .setMultiChoiceItems(PerformanceLog.LABELS,selected,(d,i,on)->selected[i]=on)
                .setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{
                    int mask=0;
                    for(int i=0;i<selected.length;i++)if(selected[i])mask|=1<<i;
                    if(mask==0||Integer.bitCount(mask)>3){notice("Choose one, two or three channels");return;}
                    channels=mask;
                    getPreferences(MODE_PRIVATE).edit().putInt("channels",channels).apply();
                    refresh();
                }).show();
    }
    private void chooseStorage(){
        final int[] caps={32,64,128};
        fileWork.execute(()->{
            long bytes=0;
            File[] files=performanceDir().listFiles();
            if(files!=null)for(File f:files)if(f.isFile())bytes+=f.length();
            String title=String.format(Locale.US,"Performance storage · %.1f MiB used",bytes/1048576.0);
            runOnUiThread(()->{if(!destroyed&&logger&&foreground)new AlertDialog.Builder(this).setTitle(title)
                    .setSingleChoiceItems(new String[]{"32 MiB","64 MiB","128 MiB"},cap==32?0:cap==128?2:1,(d,i)->{
                        cap=caps[i];getPreferences(MODE_PRIVATE).edit().putInt("cap",cap).apply();d.dismiss();
                    }).setNegativeButton("Close",null).show();});
        });
    }
    private void showHistory(){
        File current=recorder!=null&&!recorder.finished()?recorder.file:null;
        fileWork.execute(()->{
            File[] files=performanceDir().listFiles((dir,name)->name.endsWith(".csv")&&!new File(dir,name).equals(current));
            if(files==null||files.length==0){runOnUiThread(()->notice("No saved performance sessions yet"));return;}
            Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            String[] names=new String[files.length];
            long bytes=0;
            for(int i=0;i<files.length;i++){
                bytes+=files[i].length();
                try{
                    PerformanceLog.History info=PerformanceLog.read(files[i],-1,false);
                    names[i]=info.name+" · "+PerformanceLog.duration(info.duration)+" · "+info.count+" samples · "+Integer.bitCount(info.channels)+" graph channels\n"+info.utc+" · "+info.state.replace('_',' ');
                }catch(IOException e){names[i]=files[i].getName()+" · unreadable";}
            }
            String title=String.format(Locale.US,"Session history · %.1f MiB saved",bytes/1048576.0);
            runOnUiThread(()->{if(!destroyed&&logger&&foreground)new AlertDialog.Builder(this).setTitle(title)
                    .setItems(names,(d,i)->loadReview(files[i],Long.MAX_VALUE)).setNegativeButton("Close",null).show();});
        });
    }
    private void loadReview(File file,long end){
        long selectedEnd=review==null||end==Long.MAX_VALUE?end:Math.min(end,review.duration);
        fileWork.execute(()->{
            try{
                PerformanceLog.History result=PerformanceLog.read(file,selectedEnd,true);
                runOnUiThread(()->{if(!destroyed&&logger&&foreground){review=result;reviewFile=file;reviewEnd=Math.min(selectedEnd,result.duration);refresh();}});
            }catch(IOException e){runOnUiThread(()->notice("Cannot read session: "+e.getMessage()));}
        });
    }
    private void showSummary(){
        PerformanceLog.Stats stats=review.stats;
        StringBuilder message=new StringBuilder("Valid snapshots · minimum / maximum / average\n");
        for(int i=0;i<PerformanceLog.KEYS.length;i++){
            message.append('\n').append(PerformanceLog.LABELS[i]).append(" ( ").append(PerformanceLog.UNITS[i]).append(" )  ");
            int count=stats.count[i];
            if(count==0)message.append("—");
            else message.append(LoggerLayout.number(stats.min[i])).append(" / ").append(LoggerLayout.number(stats.max[i]))
                    .append(" / ").append(LoggerLayout.number(stats.sum[i]/count)).append("    n=").append(count);
        }
        new AlertDialog.Builder(this).setTitle("Session summary").setMessage(message).setPositiveButton("Done",null).show();
    }
    private void deleteReview(){
        File selected=reviewFile;
        new AlertDialog.Builder(this).setTitle("Delete "+review.name+"?")
                .setMessage("This removes the saved session from the radio.").setNegativeButton("Cancel",null)
                .setPositiveButton("Delete",(d,w)->fileWork.execute(()->{
                    boolean deleted=selected.delete();
                    runOnUiThread(()->{if(destroyed)return;if(deleted&&selected.equals(reviewFile)){review=null;reviewFile=null;refresh();}notice(deleted?"Session deleted":"Could not delete session");});
                })).show();
    }
    private void editWeight(){EditText e=new EditText(this);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);e.setText(String.format(Locale.US,"%.0f",weight));new AlertDialog.Builder(this).setTitle("Total vehicle weight (lb)").setMessage("Include occupants, fuel and cargo. Wheel HP is an estimate only.").setView(e).setNegativeButton("Cancel",null).setPositiveButton("Save",(d,w)->{try{double n=Double.parseDouble(e.getText().toString());if(n<2000||n>6000||Double.isNaN(n))throw new NumberFormatException();weight=n;data.weight(n);getPreferences(MODE_PRIVATE).edit().putFloat("weight",(float)n).apply();refresh();}catch(NumberFormatException ex){setStatus("Weight must be 2000 to 6000 lb");}}).show();}
    private void chooseStyle(){final String[] items={"Horizon — synthwave neon cockpit","Track — minimal performance view","GT Obsidian — dark OEM-plus cockpit"};new AlertDialog.Builder(this).setTitle("Dashboard style").setSingleChoiceItems(items,style,(d,which)->{style=DashboardStyle.clamp(which);getPreferences(MODE_PRIVATE).edit().putInt("style",style).apply();refresh();d.dismiss();}).setNegativeButton("Cancel",null).show();}
    private boolean btPerm(){if(Build.VERSION.SDK_INT>=31&&(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},PERMISSIONS);return false;}return true;}
    private void showBluetoothTests() {
        BluetoothAttempt.Method[] methods = BluetoothAttempt.Method.values();
        String[] items = new String[methods.length + 3];
        for (int i = 0; i < methods.length; i++) items[i] = methods[i].label;
        items[methods.length + 0] = showSystemBars ? "Use fullscreen" : "Show Android system bars";
        items[methods.length + 1] = "Discovery settle delay · " + settleMs + " ms";
        items[methods.length + 2] = "Bluetooth capability report";
        new AlertDialog.Builder(this).setTitle("Bluetooth tests")
                .setItems(items,(dialog,index)->{
                    if (index < methods.length) chooseAdapter(methods[index]);
                    else if (index == methods.length) {
                        showSystemBars = !showSystemBars;
                        immersive();
                        notice(showSystemBars ? "Android system bars enabled" : "Fullscreen enabled");
                    } else if (index == methods.length + 1) chooseSettleDelay();
                    else showBluetoothCapabilities();
                }).setNegativeButton("Close",null).show();
    }

    private void chooseSettleDelay() {
        int[] delays = {350, 1000, 2000};
        new AlertDialog.Builder(this).setTitle("Discovery settle delay")
                .setItems(new String[]{"350 ms (default)", "1 second", "2 seconds"},
                        (dialog,index)->{settleMs = delays[index];notice("Discovery delay set to " + settleMs + " ms");})
                .setNegativeButton("Cancel",null).show();
    }

    private void showBluetoothCapabilities() {
        String report = "Android " + Build.VERSION.RELEASE + " (API " + Build.VERSION.SDK_INT + ")"
                + "\nBluetooth adapter: " + (bluetooth == null ? "Unavailable" : "Present")
                + "\nBluetooth settings activity: " + (bluetoothSettings().resolveActivity(getPackageManager()) == null ? "Not resolved" : "Available")
                + "\nStock Settings components: " + pairingComponents()
                + "\nWindow: " + (showSystemBars ? "System bars" : "Fullscreen")
                + "\nDiscovery settle delay: " + settleMs + " ms";
        new AlertDialog.Builder(this).setTitle("Bluetooth capability report").setMessage(report)
                .setNeutralButton("Open settings",(d,w)->{
                    try { startActivity(bluetoothSettings()); }
                    catch (ActivityNotFoundException | SecurityException e) { notice("Android Bluetooth settings unavailable"); }
                }).setPositiveButton("Close",null).show();
    }

    private Intent bluetoothSettings() { return new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS); }

    private String pairingComponents() {
        try {
            PackageInfo settings = getPackageManager().getPackageInfo("com.android.settings",
                    PackageManager.GET_ACTIVITIES | PackageManager.GET_RECEIVERS);
            return "dialog=" + hasComponent(settings.activities,".BluetoothPairingDialog")
                    + " / receiver=" + hasComponent(settings.receivers,".BluetoothPairingRequest");
        } catch (PackageManager.NameNotFoundException | SecurityException e) {
            return "Settings package not visible";
        }
    }

    private static boolean hasComponent(ActivityInfo[] components, String suffix) {
        if (components != null) for (ActivityInfo component : components) {
            if (component.name.endsWith(suffix)) return true;
        }
        return false;
    }

    private void chooseAdapter(BluetoothAttempt.Method mode) {
        if (session != null || waiting() || picker != null) return;
        method = mode;
        if (demo) { demo = false; setStatus("OFFLINE | Demo ended"); }
        if (bluetooth == null) { setStatus("Bluetooth unavailable on radio"); return; }
        if (!btPerm()) return;
        if (!bluetooth.isEnabled()) {
            try { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT); }
            catch (ActivityNotFoundException | SecurityException e) { setStatus("Enable Bluetooth in radio settings"); }
            return;
        }
        discoveryEvents.clear();
        if (mode == BluetoothAttempt.Method.SAVED) {
            String address = getPreferences(MODE_PRIVATE).getString("last_bluetooth_address", "");
            if (BluetoothAdapter.checkBluetoothAddress(address)) selectDevice(bluetooth.getRemoteDevice(address),mode);
            else notice("Select the LX in Connect or BT Tests once. Then try the saved-device test.");
            return;
        }
        showPicker(mode);
    }

    private void showPicker(BluetoothAttempt.Method mode) {
        devices.clear();
        for (BluetoothDevice device : bluetooth.getBondedDevices()) {
            if (mode != BluetoothAttempt.Method.PARKED || "OBDLink LX".equals(BluetoothAttempt.family(device)))
                devices.put(device.getAddress(),device);
        }
        if (mode == BluetoothAttempt.Method.PARKED && devices.isEmpty()) { notice("Pair the OBDLink LX first"); return; }
        if (mode.pairedOnly() && devices.isEmpty()) { notice("No paired Bluetooth devices"); return; }
        ListView list = new ListView(this);
        rows = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent,view,pos,id)->{
            BluetoothDevice selected = new ArrayList<>(devices.values()).get(pos);
            picker.dismiss();
            if (mode == BluetoothAttempt.Method.PARKED) {
                new AlertDialog.Builder(this).setTitle("Parked test - OBDLink LX")
                        .setMessage("Stay parked. After Start, open Kia's Device Connections list within 30 seconds. "
                                + "Leave it open for 95 seconds. One read-only session can run behind it for up to 60 seconds. "
                                + "Return to Setup and tap Disconnect / cancel to stop early.")
                        .setPositiveButton("Start", (d,w) -> { if (foreground && !destroyed) selectDevice(selected,mode); })
                        .setNegativeButton("Cancel",null).show();
            } else selectDevice(selected, mode);
        });
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(mode.label).setView(list).setNegativeButton("Cancel",null);
        if (!mode.pairedOnly()) dialog.setPositiveButton("Scan",null);
        picker = dialog.create();
        picker.setOnDismissListener(d->{
            if (!waiting() && session == null && (status.startsWith("SCAN") || status.startsWith("SELECT"))) {
                cancelDiscovery();
                setStatus("OFFLINE | Adapter selection closed");
            }
            picker = null;
            rows = null;
        });
        picker.show();
        if (!mode.pairedOnly()) picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->scan());
        setStatus(mode.pairedOnly() ? "SELECT | Paired adapter" : "SELECT | Paired adapter or Scan");
        refreshPicker();
    }

    private void scan() {
        if (method.pairedOnly() || method == BluetoothAttempt.Method.SAVED || waiting() || session != null) return;
        if (Build.VERSION.SDK_INT>=23 && Build.VERSION.SDK_INT<31 &&
                checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION},PERMISSIONS);
            return;
        }
        if (bluetooth.isDiscovering()) return;
        if (bluetooth.startDiscovery()) { setStatus("SCANNING | Bluetooth devices");picker.setTitle("Scanning for adapters…"); }
        else setStatus("SCAN FAILED | Try radio Bluetooth settings");
    }

    private void refreshPicker() {
        if (picker == null) return;
        rows.clear();
        for (BluetoothDevice device : devices.values()) {
            String name = device.getName();
            rows.add((name == null || name.trim().isEmpty() ? "Unnamed device" : name) + "  / " + describeDevice(device)
                    + (device.getBondState()==BluetoothDevice.BOND_BONDED ? "  / Paired" : ""));
        }
        if (!bluetooth.isDiscovering()) picker.setTitle(method.label);
    }

    private void cancelDiscovery() {
        if (bluetooth!=null && (Build.VERSION.SDK_INT<31 || checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)==PackageManager.PERMISSION_GRANTED)
                && bluetooth.isDiscovering()) bluetooth.cancelDiscovery();
    }

    private String describeDevice(BluetoothDevice device) {
        try {
            android.bluetooth.BluetoothClass type = device.getBluetoothClass();
            return BluetoothAttempt.typeName(device.getType()) + " / class " + (type == null ? "Unavailable" : type.getDeviceClass());
        } catch (RuntimeException e) { return e.getClass().getSimpleName(); }
    }

    private boolean waiting() {
        if (attempt == null) return false;
        BluetoothAttempt.Phase phase = attempt.phase();
        return phase == BluetoothAttempt.Phase.NEW || phase == BluetoothAttempt.Phase.PAIR || phase == BluetoothAttempt.Phase.INSPECT;
    }

    private void selectDevice(BluetoothDevice d, BluetoothAttempt.Method mode) {
        if (session != null || waiting() || !btPerm()) return;
        generation.next();
        demo = false;
        if (mode != BluetoothAttempt.Method.INSPECT) lastDevice = d;
        getPreferences(MODE_PRIVATE).edit().putString("last_bluetooth_address",d.getAddress()).apply();
        timeline.clear();
        data = new Telemetry();
        data.weight(weight);
        log = null;
        try { log = new CsvLog(new File(getFilesDir(), "logs")); }
        catch (IOException | SecurityException e) { notice("CSV unavailable for this attempt"); }
        final BluetoothAttempt current = new BluetoothAttempt(d, log);
        attempt = current;
        current.row("selected_test",mode.label);
        current.row("selected_device",BluetoothAttempt.family(d) + " / " + describeDevice(d));
        current.row("environment","Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                + " / system bars=" + showSystemBars + " / window focus=" + hasWindowFocus()
                + " / Bluetooth settings=" + (bluetoothSettings().resolveActivity(getPackageManager()) != null));
        current.row("aosp_pairing_components", pairingComponents());
        for (String event : discoveryEvents) current.row("before_selection",event);
        discoveryEvents.clear();
        if (mode == BluetoothAttempt.Method.PARKED) {
            if (log == null) {
                current.finish("Parked test cancelled | CSV unavailable");
                advance(current);
                return;
            }
            current.armParked();
            waitForSettings(current);
        } else prepareConnection(current,mode);
    }

    private void waitForSettings(BluetoothAttempt current) {
        if (destroyed || current != attempt || !current.parkedActive()) return;
        long remaining = current.waitRemaining(SystemClock.elapsedRealtime());
        if (remaining > 0) {
            setStatus("Open Kia Device Connections now | Test in " + ((remaining+999)/1000) + " s");
            handler.postDelayed(() -> waitForSettings(current),Math.min(1000,remaining));
            return;
        }
        current.row("parked_start","Forte foreground=" + foreground + " / focus=" + hasWindowFocus());
        prepareConnection(current,BluetoothAttempt.Method.PARKED);
    }

    private void prepareConnection(BluetoothAttempt current, BluetoothAttempt.Method mode) {
        setStatus("WAITING | Bluetooth discovery to finish");
        try {
            boolean discovering = bluetooth.isDiscovering();
            current.row("initial_discovery",Boolean.toString(discovering));
            if (current.parkedActive() && (discovering || !bluetooth.isEnabled())) {
                current.finish("Test skipped | Bluetooth off or scanning in Settings");
                advance(current);
                return;
            }
            discoveryDrain = new DiscoveryDrain(SystemClock.elapsedRealtime(),settleMs,discovering);
            current.row("cancelDiscovery",discovering ? Boolean.toString(bluetooth.cancelDiscovery()) : "Already idle");
            current.row("settle_ms",Integer.toString(settleMs));
            awaitDiscovery(current,mode,discoveryDrain);
        } catch (RuntimeException e) { stopDiscoveryWait(current,e); }
    }

    private void stopDiscoveryWait(BluetoothAttempt current, RuntimeException error) {
        current.finish("DISCOVERY CHECK FAILED | " + error.getClass().getSimpleName());
        advance(current);
    }

    private void awaitDiscovery(BluetoothAttempt current, BluetoothAttempt.Method mode, DiscoveryDrain drain) {
        if (destroyed || current != attempt || current.phase() != BluetoothAttempt.Phase.NEW) return;
        DiscoveryDrain.Result result;
        try { result = drain.check(SystemClock.elapsedRealtime(),bluetooth.isDiscovering()); }
        catch (RuntimeException e) { stopDiscoveryWait(current,e);return; }
        if (result == DiscoveryDrain.Result.WAIT) {
            handler.postDelayed(()->awaitDiscovery(current,mode,drain),100);
            return;
        }
        if (result == DiscoveryDrain.Result.TIMED_OUT) {
            current.finish("DISCOVERY TIMEOUT | Bluetooth failed to settle");
            advance(current);
            return;
        }
        current.row("discovery_before_operation","false after settling");
        current.row("discovery_finished_broadcast",Boolean.toString(drain.sawFinished()));
        discoveryDrain = null;
        if (current.parkedActive() && !current.inStartWindow(SystemClock.elapsedRealtime())) {
            current.finish("Test expired | Start again while parked");
            advance(current);
            return;
        }
        current.begin(mode);
        if (current.phase() == BluetoothAttempt.Phase.PAIR || current.phase() == BluetoothAttempt.Phase.INSPECT) {
            boolean servicesOnly = current.phase() == BluetoothAttempt.Phase.INSPECT;
            setStatus(servicesOnly ? "INSPECTING | Bluetooth services (12 s)" : "PAIRING | Android prompt (30 s)");
            handler.postDelayed(() -> {
                if (destroyed || attempt != current || !waiting()) return;
                current.timeout();
                advance(current);
            }, servicesOnly ? BluetoothAttempt.INSPECT_MS : BluetoothAttempt.PAIR_MS);
        } else advance(current);
    }

    private void advance(BluetoothAttempt current) {
        if (destroyed || current != attempt) return;
        if (current.phase() == BluetoothAttempt.Phase.READY) {
            if (current.parkedActive() || (foreground && btPerm())) startSession(current);
            else {
                current.finish("PAIRED | Open Setup and reconnect");
                setStatus(current.outcome());
            }
        } else if (current.phase() == BluetoothAttempt.Phase.DONE && session == null) {
            setStatus(current.outcome());
        } else refresh();
    }

    private void startSession(BluetoothAttempt current) {
        current.handoff();
        closingSerial = false;
        final int token = generation.current();
        setStatus("OPENING SERIAL | Bluetooth SPP");
        session = new SerialSession(current, data, new SerialSession.Listener() {
            public void status(String s) {
                runOnUiThread(() -> { if (generation.active(token) && !destroyed && !closingSerial) setStatus(s); });
            }
            public void ended(String s) {
                runOnUiThread(() -> {
                    if (generation.active(token) && !destroyed) {
                        stopRecording("connection_ended");
                        session = null;
                        data = data.offlineCopy();
                        if (!closingSerial) setStatus("OFFLINE | " + s);
                        else refresh();
                        closingSerial = false;
                    }
                });
            }
        });
        new Thread(session, "Forte OBD SPP").start();
        refresh();
    }

    private void disconnect(String message) {
        stopRecording("disconnected");
        if (session != null) {
            closingSerial = true;
            session.close();
        } else {
            generation.next();
            if (waiting()) attempt.finish(message == null ? "Activity closed" : message);
        }
        data = data.offlineCopy();
        if (message != null) setStatus(message);
    }

    private void exportCsv(){
        new AlertDialog.Builder(this).setTitle("Export diagnostic CSV")
                .setItems(new String[]{"Copy saved diagnostics to USB", "Save latest CSV elsewhere"}, (dialog, item) -> {
                    if(item==0)exportDiagnosticsToUsb();
                    else exportLatestCsv();
                }).setNegativeButton("Cancel",null).show();
    }
    private void exportLatestCsv(){
        if(log!=null){saveElsewhere(log.file(),log);return;}
        fileWork.execute(()->{
            File[] files=new File(getFilesDir(),"logs").listFiles((d,n)->n.endsWith(".csv"));
            if(files!=null)Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            runOnUiThread(()->{if(destroyed||!foreground)return;if(files==null||files.length==0)notice("No diagnostic CSV yet");else saveElsewhere(files[0],null);});
        });
    }
    private void exportDiagnosticsToUsb(){
        CsvLog active=log;
        fileWork.execute(()->{
            File[] saved=new File(getFilesDir(),"logs").listFiles(file->file.getName().endsWith(".csv")&&file.length()>0);
            exportToUsb(saved,active);
        });
    }
    private void requestExport(File file,CsvLog active){
        new AlertDialog.Builder(this).setTitle("Export performance CSV")
                .setItems(new String[]{"Copy this session to USB", "Save CSV elsewhere"}, (dialog, item) -> {
                    if(item==0)fileWork.execute(()->exportToUsb(new File[]{file},active));
                    else saveElsewhere(file,active);
                }).setNegativeButton("Cancel",null).show();
    }
    private void exportToUsb(File[] files,CsvLog active){
        if(files==null||files.length==0){showExportResult("No CSVs to copy", "Run a diagnostic attempt or record a session first.");return;}
        try{
            File root=UsbCsvExport.findStick(new File("/storage/usb0"),new File("/storage/usb1"));
            File folder=new File(root,UsbCsvExport.ROOT_FOLDER);
            int copied=0;
            String failure="";
            for(File file:files){
                UsbCsvExport.findStick(root);
                CsvLog openLog=active!=null&&file.equals(active.file())?active:null;
                try{
                    UsbCsvExport.copy(folder,file.getName(),out->copyExport(file,openLog,out));
                }catch(IOException|SecurityException first){
                    if(copied!=0||!folder.getParentFile().equals(root)){failure=first.getMessage();break;}
                    try{
                        folder=usbAppFolder(root);
                        UsbCsvExport.copy(folder,file.getName(),out->copyExport(file,openLog,out));
                    }catch(IOException|SecurityException second){failure=second.getMessage();break;}
                }
                copied++;
            }
            String path=folder.getCanonicalPath().substring(root.getCanonicalPath().length()+1);
            if(copied==files.length)showExportResult("Saved to USB",copied+" CSV file(s) in "+path+". Keep the USB inserted until this message appears.");
            else showExportResult("USB copy incomplete",copied+" of "+files.length+" CSV file(s) saved to "+path+". "+failure);
        }catch(IOException|SecurityException e){showExportResult("USB export unavailable",e.getMessage());}
    }
    private File usbAppFolder(File root)throws IOException{
        String mount=root.getCanonicalPath()+File.separator;
        for(File folder:getExternalFilesDirs("exports")){
            if(folder!=null&&folder.getCanonicalPath().startsWith(mount))return folder;
        }
        return new File(root,"Android/data/"+getPackageName()+"/files/exports");
    }
    private void showExportResult(String title,String message){
        runOnUiThread(()->{if(!destroyed&&foreground)new AlertDialog.Builder(this).setTitle(title)
                .setMessage(message).setPositiveButton("OK",null).show();});
    }
    private void saveElsewhere(File file,CsvLog active){
        exportFile=file;exportLog=active;
        Intent intent=new Intent(Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(Intent.CATEGORY_OPENABLE);intent.setType("text/csv");intent.putExtra(Intent.EXTRA_TITLE,file.getName());
        try{startActivityForResult(intent,EXPORT);}
        catch(ActivityNotFoundException|SecurityException e){
            exportFile=null;exportLog=null;
            fileWork.execute(()->exportFallback(file,active));
        }
    }
    private void exportFallback(File file,CsvLog active){
        File temp=null;
        try{
            File folder=getExternalFilesDir("exports");
            if(folder==null)throw new IOException("External storage is unavailable");
            temp=File.createTempFile("Forte-export-",".partial",folder);
            try(OutputStream stream=new FileOutputStream(temp)){copyExport(file,active,stream);}
            File target=new File(folder,file.getName());
            if(target.exists())target=new File(folder,System.currentTimeMillis()+"-"+file.getName());
            if(target.exists()||!temp.renameTo(target))throw new IOException("Could not finish export");
            String message="Saved: "+target.getAbsolutePath();
            runOnUiThread(()->notice(message));
        }catch(IOException|SecurityException e){runOnUiThread(()->notice("CSV export failed: "+e.getMessage()));}
        finally{if(temp!=null&&temp.exists())temp.delete();}
    }
    private static void copyExport(File file,CsvLog active,OutputStream out)throws IOException{
        if(active!=null){active.copyTo(out);return;}
        try(InputStream in=new FileInputStream(file)){byte[] b=new byte[8192];int n;while((n=in.read(b))!=-1)out.write(b,0,n);}
    }
    @Override public void onRequestPermissionsResult(int req,String[] p,int[] grants){super.onRequestPermissionsResult(req,p,grants);if(req!=PERMISSIONS)return;for(int g:grants)if(g!=PackageManager.PERMISSION_GRANTED){setStatus("Bluetooth permission denied");return;}if(grants.length>0){if(picker==null)chooseAdapter(method);else scan();}}
    @Override protected void onActivityResult(int req,int result,Intent i){
        super.onActivityResult(req,result,i);
        if(req==ENABLE_BT&&result==RESULT_OK)chooseAdapter(method);
        if(req!=EXPORT)return;
        File file=exportFile;CsvLog active=exportLog;exportFile=null;exportLog=null;
        if(result!=RESULT_OK||i==null||i.getData()==null||file==null)return;
        android.net.Uri target=i.getData();
        fileWork.execute(()->{
            try(OutputStream out=getContentResolver().openOutputStream(target)){
                if(out==null)throw new IOException("No output stream");
                copyExport(file,active,out);
            }catch(IOException|SecurityException e){
                String message="CSV export failed: "+e.getMessage()+" · Check for a partial export";
                runOnUiThread(()->notice(message));
                return;
            }
            runOnUiThread(()->notice("CSV exported"));
        });
    }
}
