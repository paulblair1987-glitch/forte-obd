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
    // 0.4.5: Kia's hands-free client reports its state with this vendor broadcast. Listening only.
    private static final String HFP_STATE = "com.broadcom.bt.hfdevice.profile.action.CONNECTION_STATE_CHANGED";
    private static final String[] WATCH_STATES = {
        "GT Performance in front · phone connected by Bluetooth",
        "GT Performance in front · Android Auto running",
        "Kia Bluetooth Connections screen in front",
        "GT Performance in front · phone Bluetooth off",
        "Other · note the conditions yourself"};
    private String watchState = WATCH_STATES[4];
    private long watchLead = BluetoothAttempt.WATCH_LEAD_MS;
    private final Handler handler=new Handler();
    private final Map<String,BluetoothDevice> devices=new LinkedHashMap<>();
    private final ArrayDeque<String> discoveryEvents = new ArrayDeque<>();
    private BluetoothAdapter bluetooth; private BluetoothDevice lastDevice;
    private BluetoothAttempt attempt;
    private DiscoveryDrain discoveryDrain;
    private Button inspect, exportButton, relayButton;
    private boolean lastWasRelay;
    private Button demoButton;
    private static final String RELAY_ADDRESS = "live_relay_address";
    private static final String LIVE_ADDRESS = "live_address";
    private CallHold callHold;
    private BluetoothAttempt.Method method = BluetoothAttempt.Method.EXPLICIT;
    private boolean showSystemBars, closingSerial;
    private int settleMs = 350;
    private AlertDialog picker; private ArrayAdapter<String> rows;
    private String manualStop="";
    private long previousDraw,lastDrawLog;
    private SerialSession session; private CsvLog log; private File exportFile; private CsvLog exportLog;
    private final ExecutorService fileWork=Executors.newSingleThreadExecutor();
    private final ArrayDeque<PerformanceLog.Frame> timeline=new ArrayDeque<>();
    private final ArrayDeque<PerformanceLog.Frame> demoTimeline=LoggerLayout.demo(120000);
    private PerformanceLog recorder;
    private CsvLog driveDiagnostics;
    private PerformanceLog.History review;
    private File reviewFile;
    private long reviewEnd;
    private boolean logger;
    private int channels=PerformanceLog.DEFAULT_CHANNELS, range=60, cap=64;
    private final Generation generation=new Generation(); private boolean foreground,setup,demo,destroyed;
    private Telemetry data=new Telemetry(); private double weight=Telemetry.DEFAULT_WEIGHT; private int style=DashboardStyle.DEFAULT;
    private String status="Wait for Ready on phone • tap RELAY";
    private DashboardView dash; private TextView diagnostics, headline, setupClock; private Button connect;
    private long shownMinute = Long.MIN_VALUE;
    private String localTime = "";
    private final Runnable tick=new Runnable(){public void run(){if(!foreground||destroyed)return;monitor();sample();refresh();handler.postDelayed(this,200);}};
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
            BluetoothDevice device;
            // 0.4.5: a vendor broadcast can carry extras this app cannot read. Ignore it rather than fail.
            try { device = intent.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE); }
            catch (RuntimeException unreadable) { return; }
            if (device == null) return;
            if (BluetoothDevice.ACTION_FOUND.equals(action)) {
                discoveryEvent("ACTION_FOUND " + BluetoothAttempt.family(device) + " / " + describeDevice(device));
                if (picker != null && picker.isShowing() && !method.pairedOnly()) {
                    if (method==BluetoothAttempt.Method.EXPLICIT && knownPhone(device)) return;
                    devices.put(device.getAddress(), device);
                    refreshPicker();
                }
            }
            BluetoothAttempt current = attempt;
            if (current == null || !current.device.equals(device) || current.phase() == BluetoothAttempt.Phase.DONE) return;
            if (BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action) || HFP_STATE.equals(action)) {
                boolean audio = !HFP_STATE.equals(action);
                int state = profileExtra(intent, BluetoothProfile.EXTRA_STATE, false);
                current.link(LinkWatch.profile(audio, state));
                current.observe(audio ? "selected_A2DP" : "selected_HFP",
                        profileExtra(intent, BluetoothProfile.EXTRA_PREVIOUS_STATE, true) + " -> " + state);
                return;
            }
            if (BluetoothDevice.ACTION_ACL_DISCONNECT_REQUESTED.equals(action)) {
                current.observe("ACTION_ACL_DISCONNECT_REQUESTED", "Selected adapter");
                return;
            }
            if (BluetoothDevice.ACTION_UUID.equals(action)) {
                current.link(LinkWatch.Kind.UUID);
                current.uuids(device, intent.getParcelableArrayExtra(BluetoothDevice.EXTRA_UUID));
            } else if (BluetoothDevice.ACTION_BOND_STATE_CHANGED.equals(action)) {
                current.bondChanged(device, intent.getIntExtra(BluetoothDevice.EXTRA_PREVIOUS_BOND_STATE, -1),
                        intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1), intent.hasExtra(BluetoothAttempt.REASON),
                        intent.getIntExtra(BluetoothAttempt.REASON, -1), Build.VERSION.SDK_INT == 19);
            } else if (BluetoothDevice.ACTION_PAIRING_REQUEST.equals(action)) {
                int variant = intent.getIntExtra(BluetoothAttempt.PAIRING_VARIANT, -1);
                current.observe("ACTION_PAIRING_REQUEST", "variant=" + variant + " / windowFocus=" + hasWindowFocus());
            } else if (BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)) {
                current.link(LinkWatch.Kind.ACL_UP);
                current.observe("ACTION_ACL_CONNECTED", "Selected adapter");
            } else if (BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action)) {
                current.link(LinkWatch.Kind.ACL_DOWN);
                current.observe("ACTION_ACL_DISCONNECTED", "Selected adapter");
            } else return;
            advance(current);
        }
    };

    /** Reads a profile state. Kia's hands-free broadcast may name its extras differently from Android's. */
    private static int profileExtra(Intent intent, String standard, boolean previous) {
        int value = intent.getIntExtra(standard, -1);
        if (value >= 0) return value;
        try {
            Bundle extras = intent.getExtras();
            if (extras != null) for (String key : extras.keySet()) {
                Object item = extras.get(key);
                if (key == null || !(item instanceof Integer)) continue;
                String name = key.toUpperCase(Locale.US);
                if (name.endsWith("STATE") && name.contains("PREV") == previous) return (Integer) item;
            }
        } catch (RuntimeException ignored) { }
        return -1;
    }

    private void discoveryEvent(String event) {
        if (attempt != null && attempt.phase() != BluetoothAttempt.Phase.DONE) attempt.observe("discovery_event", event);
        else {
            if (discoveryEvents.size() >= 24) discoveryEvents.removeFirst();
            discoveryEvents.addLast(SystemClock.elapsedRealtime() + " ms " + event);
        }
    }
    @Override protected void onCreate(Bundle b){super.onCreate(b);getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON|WindowManager.LayoutParams.FLAG_FULLSCREEN);immersive();
        bluetooth=BluetoothAdapter.getDefaultAdapter();SharedPreferences prefs=getPreferences(MODE_PRIVATE);weight=prefs.getFloat("weight",(float)Telemetry.DEFAULT_WEIGHT);style=DashboardStyle.clamp(prefs.getInt("style",DashboardStyle.DEFAULT));data.weight(weight);
        restoreConnection(prefs);
        channels=prefs.getInt("channels",PerformanceLog.DEFAULT_CHANNELS);cap=prefs.getInt("cap",64);
        IntentFilter filter = new IntentFilter();
        for (String action : new String[]{BluetoothDevice.ACTION_FOUND, BluetoothDevice.ACTION_BOND_STATE_CHANGED,
                BluetoothDevice.ACTION_PAIRING_REQUEST, BluetoothDevice.ACTION_ACL_CONNECTED,
                BluetoothDevice.ACTION_ACL_DISCONNECTED, BluetoothDevice.ACTION_UUID,
                BluetoothDevice.ACTION_ACL_DISCONNECT_REQUESTED, BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED, HFP_STATE,
                BluetoothAdapter.ACTION_DISCOVERY_STARTED, BluetoothAdapter.ACTION_DISCOVERY_FINISHED,
                BluetoothAdapter.ACTION_STATE_CHANGED}) filter.addAction(action);
        registerReceiver(events,filter);loadBoard();showDashboard();}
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
    @Override protected void onStart() {
        super.onStart();
        foreground = true;syncFactory();
        finishCallHold("Dashboard visible");
        if(!cancelled&&returning(SystemClock.elapsedRealtime())){
            tries=0;nextAttach=SystemClock.elapsedRealtime()+900;
            if(session!=null&&!closingSerial&&status.startsWith("LIVE"))forgetReturn();
        }
        activityEvent("Started");
        if(attempt!=null)attempt.observe("screen","foreground");
        handler.removeCallbacks(tick);
        handler.post(tick);
    }
    @Override protected void onPause(){activityEvent("Paused");super.onPause();}
    @Override protected void onResume() {
        super.onResume();
        shownMinute = Long.MIN_VALUE;
        activityEvent("Resumed");
        refresh();
    }

    private String radioTime() {
        long wallTime = System.currentTimeMillis();
        long minute = wallTime / 60000;
        if (minute != shownMinute) {
            localTime = android.text.format.DateFormat.getTimeFormat(this).format(new Date(wallTime));
            shownMinute = minute;
        }
        return localTime;
    }
    private void finishCallHold(String reason) {
        if (callHold == null) return;
        handler.removeCallbacks(callCheck);
        if (callHold.confirmed()) activityEvent("Call hold ended | " + reason);
        callHold = null;
    }

    private final Runnable callCheck = new Runnable() {
        @Override public void run() {
            if (callHold == null || foreground || destroyed || closingSerial || session == null) return;
            long now = SystemClock.elapsedRealtime();
            boolean confirmed = callHold.confirmed();
            if (!callHold.keep(StockScreens.foreground(DashboardActivity.this), now)) {
                finishCallHold("Left call screen");
                disconnect(returning(SystemClock.elapsedRealtime())?"OFFLINE | Dashboard left. Rejoining on return":"OFFLINE | Dashboard left. Reconnect manually");
                return;
            }
            if (!confirmed && callHold.confirmed()) activityEvent("Kia call screen | Keeping OBD live");
            sample();
            handler.postDelayed(this, 200);
        }
    };

    @Override protected void onStop() {
        foreground = false;syncFactory();
        rememberReturn();
        activityEvent("Stopped");
        if(attempt!=null)attempt.observe("screen","background");
        handler.removeCallbacks(tick);
        boolean parked = attempt != null && attempt.parkedActive();
        boolean normalSession = session != null && !attempt.socketOnly() && !parked;
        if (normalSession && !closingSerial && !isFinishing() && Build.VERSION.SDK_INT <= 20) {
            // GET_TASKS on Gen5W can identify the factory call UI. Never cover or dismiss it.
            callHold = new CallHold(SystemClock.elapsedRealtime());
            handler.post(callCheck);
        } else {
            stopRecording("app_left");
            if (!parked && (normalSession || (attempt != null &&
                    (attempt.phase() == BluetoothAttempt.Phase.INSPECT || attempt.phase() == BluetoothAttempt.Phase.NEW))))
                disconnect(returning(SystemClock.elapsedRealtime())?"OFFLINE | Dashboard left. Rejoining on return":"OFFLINE | Dashboard left. Reconnect manually");
        }
        if (picker != null) picker.dismiss();
        super.onStop();
    }
    @Override protected void onDestroy(){destroyed=true;factory.close();handler.removeCallbacksAndMessages(null);if(picker!=null)picker.dismiss();disconnect(null);fileWork.shutdown();unregisterReceiver(events);super.onDestroy();}
    @Override public void onBackPressed(){if(logger&&review!=null){review=null;reviewFile=null;refresh();}else if(setup||logger)showDashboard();else super.onBackPressed();}
    private void goToRadioHome() {
        if (isFinishing() || destroyed) return;
        rememberReturn();
        activityEvent("Home selected");
        stopRecording("home");
        disconnect("OFFLINE | Returned to radio home");

        Intent ccNcHome = new Intent(Intent.ACTION_MAIN)
                .setClassName("dev.ccnc.home", "dev.ccnc.home.HomeActivity")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP);
        if (!openHome(ccNcHome)) {
            openHome(new Intent(Intent.ACTION_MAIN)
                    .addCategory(Intent.CATEGORY_HOME)
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        }
        // If the head unit exposes neither launcher, return to the previous activity.
        finish();
    }

    private boolean openHome(Intent intent) {
        try {
            startActivity(intent);
            return true;
        } catch (ActivityNotFoundException | SecurityException unavailable) {
            return false;
        }
    }

    private void showDashboard(){showCockpit(false);}
    private void showLogger(){review=null;reviewFile=null;showCockpit(true);}
    private void showCockpit(boolean logging){logger=logging;setup=false;diagnostics=null;headline=null;setupClock=null;connect=null;dash=new DashboardView();setContentView(dash);immersive();refresh();}
    private String quickLabel() {
        return NeonLayout.quickLabel(demo,recording(),status.startsWith("LIVE") && !closingSerial,
                session!=null || waiting());
    }
    private void quickAction() {
        if (demo) { toggleDemo(); return; }
        if (recording()) { stopRecording("user_stop"); refresh(); return; }
        if (session!=null || waiting()) {
            if (!canRecord() || closingSerial) { notice("Waiting for live readings"); return; }
            if (recorder!=null && !recorder.finished()) { notice("Saving the previous drive"); return; }
            driveDiagnostics=log;
            recorder=new PerformanceLog(performanceDir(),"Road test",SystemClock.elapsedRealtime(),
                    System.currentTimeMillis(),channels,cap,200);
            linkRecording();
            sample();
            refresh();
            return;
        }
        chooseAdapter(BluetoothAttempt.Method.RELAY,true);
    }

    private boolean knownPhone(BluetoothDevice device) {
        if(device.getAddress().equals(getPreferences(MODE_PRIVATE).getString(RELAY_ADDRESS,"")))return true;
        android.bluetooth.BluetoothClass c=device.getBluetoothClass();
        return c!=null && c.getMajorDeviceClass()==android.bluetooth.BluetoothClass.Device.Major.PHONE;
    }
    private void restoreConnection(SharedPreferences prefs) {
        String address=prefs.getString(LIVE_ADDRESS,"");
        if(bluetooth!=null && BluetoothAdapter.checkBluetoothAddress(address)){
            lastDevice=bluetooth.getRemoteDevice(address);
            lastWasRelay=address.equals(prefs.getString(RELAY_ADDRESS,""));
        }
    }

    private int lighting;
    private boolean night(){
        if(lighting==2)return true;
        if(lighting!=1)return false;
        int h=Calendar.getInstance().get(Calendar.HOUR_OF_DAY);
        return h<7||h>=19;
    }
    private final Panel board=new Panel();
    private Alerts limits=new Alerts();
    private MotionLog sampling;
    private int shownMode=-1;
    private float downX;
    // A return ticket belongs only to the phone that supplied live telemetry.
    private static final String RETURN_TIME="relay_return_elapsed", RETURN_PHONE="relay_return_device";
    private void forgetReturn(){
        getPreferences(0).edit().remove(RETURN_TIME).remove(RETURN_PHONE).apply();
    }
    private void rememberReturn(){
        SharedPreferences p=getPreferences(0);
        if(!cancelled&&!demo&&session!=null&&attempt!=null&&attempt.relay()&&lastWasRelay&&lastDevice!=null
                &&status.startsWith("LIVE")&&p.getBoolean("rejoin",true))
            p.edit().putLong(RETURN_TIME,SystemClock.elapsedRealtime()).putString(RETURN_PHONE,lastDevice.getAddress()).apply();
    }
    private boolean returning(long n){
        SharedPreferences p=getPreferences(0);
        return lastWasRelay&&lastDevice!=null&&p.getBoolean("rejoin",true)
                &&RelayProtocol.returnAllowed(n,p.getLong(RETURN_TIME,-1),p.getString(RETURN_PHONE,""),lastDevice.getAddress());
    }
    private long nextAttach;
    private int tries;
    private boolean cancelled;
    private void loadBoard(){
        SharedPreferences p=getPreferences(0);
        lighting=p.getInt("lighting",0);board.palette=Math.max(0,Math.min(3,p.getInt("accent",0)));
        for(int i=0;i<12;i++){
            int v=p.getInt("slot"+i,board.custom[i]);
            for(int x:Panel.OPTIONS)if(x==v)board.custom[i]=x;
            board.kind[i]=Math.max(0,Math.min(3,p.getInt("kind"+i,0)));
        }
        for(int i=0;i<5;i++)limits.limit[i]=p.getFloat("advisory"+i,0);
    }
    private boolean editing(){
        if(demo||session==null&&!status.startsWith("LIVE"))return true;
        Double speed=data.get(13,SystemClock.elapsedRealtime());
        if(speed!=null&&speed==0)return true;
        notice("Park first. A stopped speed reading is required during a drive.");return false;
    }
    private void chooseMode(){
        if(!editing())return;
        if(attempt==null||!attempt.stream||session==null||!status.startsWith("LIVE")||demo){
            notice("Connect your phone to change recording mode.");return;
        }
        new AlertDialog.Builder(this).setTitle("Recording mode · applied by the phone")
            .setSingleChoiceItems(Profiles.LABEL,data.profile,(d,i)->{
                d.dismiss();if(!editing())return;
                data.requested.set(i);board.page=modePage(i);refresh();
            }).setNegativeButton("Cancel",null).show();
    }
    private int modePage(int i){
        return i==Profiles.FUEL?10:i==Profiles.TUNE?1:i==Profiles.CHECK?4:i==Profiles.CUSTOM?6:i==Profiles.LAB?8:i==Profiles.DAILY?2:0;
    }
    private void pages(){
        if(!editing())return;
        new AlertDialog.Builder(this).setTitle("Dashboard pages · swipe across a gauge")
            .setSingleChoiceItems(Panel.PAGES,board.page,(d,i)->{board.page=i;d.dismiss();showDashboard();})
            .setPositiveButton("Options",(d,w)->options()).setNegativeButton("Close",null).show();
    }
    private void editTile(int i){
        if(!editing())return;
        String[] names=new String[Panel.OPTIONS.length];
        for(int j=0;j<names.length;j++)names[j]=Panel.label(Panel.OPTIONS[j]);
        new AlertDialog.Builder(this).setTitle("Choose gauge "+(i+1)).setItems(names,(d,j)->
            new AlertDialog.Builder(this).setTitle("Display").setItems(Panel.KINDS,(dialog,k)->{
                board.custom[i]=Panel.OPTIONS[j];board.kind[i]=k;board.reset();
                getPreferences(0).edit().putInt("slot"+i,board.custom[i]).putInt("kind"+i,k).apply();refresh();
            }).show()).show();
    }
    private void advanced(){
        if(!editing()||session!=null||waiting()||demo)return;
        SharedPreferences p=getPreferences(0);
        String[] items={"Connect scanner directly (engine only)","Bluetooth tests",
            "Radio sensor inventory","Radio motion log · "+(p.getBoolean("motion",false)?"ON":"OFF")};
        new AlertDialog.Builder(this).setTitle("Advanced · parked").setItems(items,(d,i)->{
            if(session!=null||waiting()||demo)return;
            switch(i){
                case 0:chooseAdapter(BluetoothAttempt.Method.EXPLICIT);break;
                case 1:showBluetoothTests();break;
                case 2:new AlertDialog.Builder(this).setTitle("Radio sensors")
                    .setMessage(MotionLog.inventory(this)).setPositiveButton("Close",null).show();break;
                case 3:p.edit().putBoolean("motion",!p.getBoolean("motion",false)).apply();advanced();break;
            }
        }).setNegativeButton("Close",null).show();
    }
    private final FactoryProbe factory=new FactoryProbe();
    private void syncFactory(){
        factory.set(foreground&&!destroyed&&!demo&&getPreferences(0).getBoolean("factory_probe",false),
            session==null?null:log);
    }
    private void signalsPage(boolean vehicle){
        if(!editing())return;
        final TextView text=new TextView(this);
        text.setTextSize(19);text.setPadding(26,16,26,24);
        ScrollView scroll=new ScrollView(this);scroll.addView(text);
        AlertDialog.Builder b=new AlertDialog.Builder(this).setTitle(vehicle?"Gen5W factory signals · experimental":"Gauge sources · observation age")
            .setView(scroll).setNegativeButton("Close",null);
        if(vehicle){
            final SharedPreferences p=getPreferences(0);
            final boolean enabled=p.getBoolean("factory_probe",false);
            b.setPositiveButton(enabled?"Disable":"Enable read-only logging",(dialog,w)->{
                if(!editing())return;
                p.edit().putBoolean("factory_probe",!enabled).apply();syncFactory();signalsPage(true);
            });
        }
        final AlertDialog dialog=b.show();
        Runnable update=new Runnable(){public void run(){
            if(!dialog.isShowing()||destroyed||!foreground)return;
            long now=SystemClock.elapsedRealtime();
            Double mph=data.get(13,now);
            if(mph!=null&&mph>0){dialog.dismiss();return;}
            text.setText(vehicle?(demo?"Leave demo to read the radio":factory.describe(now)+
                "\n\nOptional · foreground only. Records to the diagnostic CSV while connected. No change to engine or gear sources."):
                Panel.sources(data,now,demo));
            handler.postDelayed(this,500);
        }};
        dialog.setOnDismissListener(x->handler.removeCallbacks(update));update.run();
    }
    private void options(){
        if(!editing())return;
        SharedPreferences p=getPreferences(0);
        String[] names={"Auto-attach saved phone · "+(p.getBoolean("attach",false)?"ON":"OFF"),
            "Tile colors","Advisory limits","Reset min / max","Reset My gauges","Brightness schedule","Import phone layout",
            "Rejoin live relay on return · "+(p.getBoolean("rejoin",true)?"ON":"OFF"),
            "Factory signals · Gen5W","Gauge sources and age"};
        new AlertDialog.Builder(this).setTitle("Drive options · parked").setItems(names,(d,i)->{
            switch(i){
                case 0:p.edit().putBoolean("attach",!p.getBoolean("attach",false)).apply();options();break;
                case 1:new AlertDialog.Builder(this).setTitle("Tile accent").setItems(Panel.PALETTES,(a,j)->{
                    board.palette=j;p.edit().putInt("accent",j).apply();refresh();}).show();break;
                case 2:advisories();break;
                case 3:data.resetPeaks();notice("Min / max cleared");break;
                case 4:new AlertDialog.Builder(this).setMessage("Reset all 12 custom tiles?").setPositiveButton("Reset",(a,j)->{
                    SharedPreferences.Editor e=p.edit();for(int k=0;k<12;k++){e.remove("slot"+k);e.remove("kind"+k);}e.apply();
                    board.custom=Panel.FIELDS[6].clone();board.kind=new int[12];board.reset();refresh();}).setNegativeButton("Cancel",null).show();break;
                case 8:signalsPage(true);break;
                case 9:signalsPage(false);break;
                case 7:forgetReturn();p.edit().putBoolean("rejoin",!p.getBoolean("rejoin",true)).apply();options();break;
                case 6:importLayout();break;
                case 5:new AlertDialog.Builder(this).setTitle("Cockpit brightness").setSingleChoiceItems(
                    new String[]{"Full","Auto dim 7 pm to 7 am","Dim"},lighting,(a,j)->{
                    lighting=j;p.edit().putInt("lighting",j).apply();a.dismiss();refresh();
                }).show();break;
            }
        }).show();
    }
    private void importLayout(){
        int[] a=data.layout;
        if(a==null||session==null||!status.startsWith("LIVE")){notice("Link the phone and open Radio layout there first.");return;}
        new AlertDialog.Builder(this).setMessage("Replace all 12 My gauges tiles with the linked phone layout?")
            .setPositiveButton("Import",(d,w)->{
                if(!editing())return;
                SharedPreferences.Editor e=getPreferences(0).edit();
                for(int i=0;i<12;i++){
                    board.custom[i]=Tiles.OPTIONS[a[i]/4];board.kind[i]=a[i]%4;
                    e.putInt("slot"+i,board.custom[i]).putInt("kind"+i,board.kind[i]);
                }
                e.apply();board.reset();board.page=6;showDashboard();
            }).setNegativeButton("Cancel",null).show();
    }
    private void advisories(){
        String[] names=Alerts.LABELS.clone();
        for(int i=0;i<5;i++)names[i]+="   ·   "+(limits.limit[i]>0?limits.limit[i]:"Off");
        new AlertDialog.Builder(this).setTitle("Advisories · off by default").setItems(names,(d,i)->{
            EditText e=new EditText(this);e.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
            e.setHint("Positive number or 0 to disable");
            new AlertDialog.Builder(this).setTitle(Alerts.LABELS[i]).setView(e).setPositiveButton("Save",(a,j)->{
                try{float v=Float.parseFloat(e.getText().toString());if(!(v>=0&&v<=1000))throw new NumberFormatException();
                    limits.limit[i]=v;limits.active[i]=false;limits.since[i]=0;getPreferences(0).edit().putFloat("advisory"+i,v).apply();
                }catch(NumberFormatException ex){notice("Limit unchanged");}
            }).setNegativeButton("Cancel",null).show();
        }).show();
    }
    private void stopSensors(){if(sampling!=null){sampling.close();sampling=null;}}
    private void monitor(){
        syncFactory();
        long n=SystemClock.elapsedRealtime();
        if(!demo&&session!=null&&status.startsWith("LIVE")){
            tries=0;
            if(shownMode!=data.profile){
                shownMode=data.profile;board.page=modePage(shownMode);
                if(log!=null)log.row(n,"profile","",Profiles.LABEL[shownMode],"","");
            }
            String text=limits.update(data,n);
            if(!text.equals(board.warning)&&log!=null)log.row(n,"alert","",text,"","");
            board.warning=text;
        }else board.warning="";
        if(!cancelled&&tries<3&&session==null&&!waiting()&&!setup&&!demo&&!logger&&!closingSerial&&
            n>=nextAttach&&hasWindowFocus()&&lastWasRelay&&lastDevice!=null&&(returning(n)||getPreferences(0).getBoolean("attach",false))){
            tries++;nextAttach=n+14000;
            try{if(bluetooth!=null&&bluetooth.isEnabled()&&lastDevice.getBondState()==BluetoothDevice.BOND_BONDED)
                    selectDevice(lastDevice,BluetoothAttempt.Method.RELAY);}
            catch(RuntimeException ignored){cancelled=true;notice("Auto-attach failed. Use RELAY.");}
        }
    }
    private void toggleDemo(){if(demo){demo=false;setStatus("OFFLINE | Demo ended; connect in Setup");}else{forgetReturn();disconnect(null);demo=true;setStatus("DEMO | No adapter connection");}refresh();}
    private class DashboardView extends View implements NeonLayout.Draw{
        private Canvas canvas;private final Paint p=new Paint(Paint.ANTI_ALIAS_FLAG);private float scale,ox,oy;
        DashboardView(){super(DashboardActivity.this);setContentDescription(logger?"Performance logger. Home at the top right. Recording controls along the bottom.":"GT Performance dashboard. Top right: Logger, Relay or Record, Setup and Home.");}
        @Override protected void onDraw(Canvas c){super.onDraw(c);canvas=c;c.drawColor(NeonLayout.BG);scale=Math.min(getWidth()/1920f,getHeight()/720f);ox=(getWidth()-1920*scale)/2;oy=(getHeight()-720*scale)/2;c.save();c.translate(ox,oy);c.scale(scale,scale);long now=SystemClock.elapsedRealtime();
            if(logger)drawLogger(this,now);
            else {
                Telemetry view=demo?Telemetry.demo(now):data;
                NeonLayout.render(this,view,now,status,demo,style,radioTime(),quickLabel());
                board.render(this,view,now,demo,status,board.page==Panel.FACTORY_PAGE?factory.dashboardValues(now):null);
                if(recording())NeonLayout.txt(this,"● REC  "+PerformanceLog.duration(now-recorder.start),956,101,15,NeonLayout.RED,true);
            }
            if(night())c.drawColor(0x44000000);
            c.restore();
            if(!demo&&!logger&&session!=null&&status.startsWith("LIVE")){
                long end=SystemClock.elapsedRealtime();
                if(log!=null&&now-lastDrawLog>=1000){
                    log.row(now,"draw","RPM,MAP,speed",data.age(12,now)+","+data.age(11,now)+","+data.age(13,now),
                        "age_ms","draw_ms "+(end-now)+" interval_ms "+(previousDraw==0?0:now-previousDraw));
                    lastDrawLog=now;
                }
                previousDraw=now;
                if(foreground)postInvalidateDelayed(65);
            }else if(foreground&&!logger&&!demo&&board.page==Panel.FACTORY_PAGE)postInvalidateDelayed(250);
        }
        public void rect(float x,float y,float w,float h,float r,int color){p.setColor(color);p.setStyle(Paint.Style.FILL);canvas.drawRoundRect(new RectF(x,y,x+w,y+h),r,r,p);}
        private final AndroidBadge gt=new AndroidBadge();
        public void badge(float x,float y,float width){gt.draw(canvas,x,y,width);}
        public void line(float x,float y,float xx,float yy,float width,int color){p.setColor(color);p.setStrokeWidth(width);p.setStrokeCap(Paint.Cap.ROUND);canvas.drawLine(x,y,xx,yy,p);}
        public void text(String s,float x,float y,float size,int color,boolean bold,int align){p.setColor(color);p.setTextSize(size);p.setTypeface(Typeface.create("sans-serif",bold?Typeface.BOLD:Typeface.NORMAL));p.setTextAlign(align==1?Paint.Align.CENTER:align==2?Paint.Align.RIGHT:Paint.Align.LEFT);canvas.drawText(s,x,y,p);}
        @Override public boolean onTouchEvent(MotionEvent event) {
            if(event.getAction()==MotionEvent.ACTION_DOWN&&scale>0)downX=(event.getX()-ox)/scale;
            if (event.getAction() != MotionEvent.ACTION_UP || scale <= 0) return true;
            float x = (event.getX()-ox)/scale, y = (event.getY()-oy)/scale;
            if (NeonLayout.DashboardButton.HOME.contains(x, y)) {
                performClick();
                goToRadioHome();
            } else if (logger) {
                if (y >= 622 && y <= 710 && x >= LoggerLayout.BUTTON_X) {
                    int action = (int)(x-LoggerLayout.BUTTON_X)/LoggerLayout.BUTTON_STEP;
                    loggerAction(action);
                    performClick();
                }
            } else {
                if(y<102&&x>=480&&x<670){chooseMode();return true;}
                if(y<102&&x>=1120&&x<1275){pages();return true;}
                if(y>120&&Math.abs(x-downX)>190){
                    if(editing())board.page=(board.page+Panel.PAGES.length+(x<downX?1:-1))%Panel.PAGES.length;
                    invalidate();return true;
                }
                if(board.page==6&&event.getEventTime()-event.getDownTime()>550&&x>=42&&x<1890&&y>=172&&y<670){
                    editTile((int)((y-172)/166)*4+(int)((x-42)/462));return true;
                }
                NeonLayout.DashboardButton button = NeonLayout.DashboardButton.at(x, y);
                if (button == null) return true;
                performClick();
                switch (button) {
                    case LOGGER: showLogger(); break;
                    case QUICK: quickAction(); break;
                    case SETUP: showSetup(); break;
                    default: break;
                }
            }
            return true;
        }
        @Override public boolean performClick(){super.performClick();return true;}
    }
    private int dp(int n){return Math.round(n*getResources().getDisplayMetrics().density);}
    private TextView label(String s,int size,int color){TextView t=new TextView(this);t.setText(s);t.setTextSize(size);t.setTextColor(color);return t;}
    private Button button(LinearLayout row,String s,Runnable action){Button b=new Button(this);b.setAllCaps(false);b.setText(s);b.setOnClickListener(v->action.run());row.addView(b,new LinearLayout.LayoutParams(0,-2,1));return b;}
    private void showSetup(){setup=true;logger=false;dash=null;LinearLayout root=new LinearLayout(this);root.setOrientation(LinearLayout.VERTICAL);root.setPadding(dp(12),dp(8),dp(12),dp(8));root.setBackgroundColor(NeonLayout.BG);
        LinearLayout top = new LinearLayout(this);
        top.setGravity(Gravity.CENTER_VERTICAL);
        top.addView(label("GT PERFORMANCE  0.5.19  /  SETUP & DIAGNOSTICS",20,NeonLayout.CYAN),
                new LinearLayout.LayoutParams(0, -2, 1));
        setupClock = label(radioTime(),20,NeonLayout.WHITE);
        setupClock.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        relayButton = new Button(this);
        relayButton.setText("Choose phone");
        relayButton.setAllCaps(false);
        relayButton.setOnClickListener(v -> chooseAdapter(BluetoothAttempt.Method.RELAY));
        demoButton = new Button(this);
        demoButton.setText(demo ? "Exit demo" : "Demo");
        demoButton.setAllCaps(false);
        demoButton.setOnClickListener(v->{toggleDemo();showDashboard();});
        top.addView(demoButton);
        top.addView(relayButton);
        top.addView(setupClock);
        root.addView(top);
        headline=label(status,16,NeonLayout.WHITE);root.addView(headline);
        LinearLayout controls = new LinearLayout(this);
        root.addView(controls);
        button(controls, "Dashboard", this::showDashboard);
        connect = button(controls, "Relay", () -> {
            if (session != null || waiting()) disconnect("OFFLINE | Cancelled / disconnected");
            else chooseAdapter(BluetoothAttempt.Method.RELAY,true);
        });
        inspect = button(controls,"Advanced",this::advanced);
        exportButton = button(controls, "Export CSV", this::exportCsv);
        button(controls, "Weight", this::editWeight);
        button(controls, "Style", this::chooseStyle);
        button(controls,"Options",this::options);
        button(controls, "Home", this::goToRadioHome);
        ScrollView sc=new ScrollView(this);diagnostics=label("",14,NeonLayout.WHITE);diagnostics.setTypeface(Typeface.MONOSPACE);sc.addView(diagnostics);root.addView(sc,new LinearLayout.LayoutParams(-1,0,1));setContentView(root);refresh();}
    private void refresh(){long now=SystemClock.elapsedRealtime();if(dash!=null)dash.invalidate();if(setupClock!=null){String time=radioTime();if(!time.contentEquals(setupClock.getText()))setupClock.setText(time);}if(headline!=null){headline.setText(demo?"DEMO | Simulated; no live log":status+(recording()?"  •  REC":""));boolean busy = session != null || waiting();
        connect.setText(busy ? "Disconnect" : "Relay");
        demoButton.setEnabled(!busy);
        connect.setEnabled(!demo);
        relayButton.setEnabled(!busy && !demo);

        inspect.setEnabled(!busy && !demo);
        exportButton.setEnabled(!waiting() && !demo);
        Telemetry t=demo?Telemetry.demo(now):data;
        StringBuilder s=new StringBuilder();
        if (attempt != null) {
            s.append(demo ? "PREVIOUS BLUETOOTH ATTEMPT  /  " : "BLUETOOTH  /  ").append(attempt.summary()).append("\n");
        } else s.append("Start Drive on your phone. Once Ready, tap Relay. For a different phone, use Choose phone.\n");
        if(!demo&&!t.timing().isEmpty())s.append(t.timing()).append("\n");
        s.append(demo ? "Simulated inputs: " : "Fresh inputs: ").append(t.freshInputs(now)).append("\n");
        s.append("PID support bitmaps: ").append(t.bitmap()).append("\n");s.append("PID  CHANNEL              VALUE | VALIDITY | AGE | SESSION RATE\n").append(t.summary(now));s.append("\nAdvertised PIDs: ");if(t.scanned()){for(int p=1;p<256;p++)if(t.supports(p))s.append(String.format(Locale.US,"%02X ",p));}else s.append("Not scanned");
        if(!t.dctState.isEmpty()){
            Dct.Sample block=t.transmission(now);
            s.append("\nTCM / ").append(block==null?("TCM live".equals(t.dctState)?"Stale":t.dctState):block.csv());
        }
        s.append("\n\nA4 gear status code: ").append(t.actualGear(now)==null?"-":t.actualGear(now)).append("\nGear: ").append(t.gear(now)==null?"-":t.gear(now)).append(" / ").append(t.gearLabel());s.append(String.format(Locale.US,"\nWheel HP model: %.0f lb | flat road | Crr .012 | CdA .68 m² | air 1.225 kg/m³\n",weight));s.append("Rate = successful samples / elapsed sample span; no radio rate assumed.\n");if(attempt!=null) s.append("\nBluetooth services seen in this attempt (may be cached):").append(attempt.serviceList());
        else s.append("CSV: Export can find the latest saved file.");
        if (attempt != null) s.append("\n\nRecent Bluetooth events\n").append(attempt.recentEvents());
        diagnostics.setText(s.toString());}}
    private void setStatus(String s){status=s;refresh();}
    private File performanceDir(){return new File(getFilesDir(),"performance");}
    private void linkRecording(){
        if(log!=null&&!data.driveId.isEmpty())log.row(SystemClock.elapsedRealtime(),"segment",data.driveId,recorder.file.getName(),"performance","");
    }
    private boolean recording(){return recorder!=null&&recorder.active();}
    private void stopRecording(String reason){if(recording()){
        if(("user_stop".equals(reason)||"usb_export".equals(reason))&&!data.driveId.isEmpty()){
            manualStop=data.driveId;
            getPreferences(MODE_PRIVATE).edit().putString("stopped_drive",manualStop).apply();
        }
        recorder.stop(reason);}}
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
                    radioTime(),reviewEnd,range,review.channels,review.frames);
            return;
        }
        String detail=demo?"Simulated telemetry. Recording is disabled.":status;
        String rate=String.format(Locale.US,"ECU rates: RPM %.2f Hz   Speed %.2f Hz   MAP %.2f Hz",data.hz(Telemetry.RPM),data.hz(Telemetry.SPEED),data.hz(Telemetry.MAP));
        if(recorder!=null&&!demo){
            long duration=recording()?now-recorder.start:recorder.elapsed();
            String mode=recording()?"Recording":!recorder.finished()?"Saving":!recorder.error().isEmpty()||recorder.count()==0?"Incomplete":"Saved · "+recorder.reason().replace('_',' ');
            detail=recorder.name+"   ·   "+mode+"   ·   "+PerformanceLog.duration(duration)+"   ·   "+recorder.count()+" saved   ·   "+recorder.dropped()+" dropped   ·   "+recorder.interval+" ms";
            if(!recorder.error().isEmpty())rate=recorder.error();
        }
        LoggerLayout.render(draw,style,demo,false,recording(),detail,demo?"Sample window includes a simulated signal dropout":rate,
                radioTime(),demo?120000:now,range,channels,demo?demoTimeline:timeline);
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
        return !exportingAll&&!demo&&session!=null&&status.startsWith("LIVE")&&(data.get(Telemetry.RPM,now)!=null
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
                    if(name.isEmpty())name="GT Performance session";
                    driveDiagnostics=log;
            recorder=new PerformanceLog(performanceDir(),name,SystemClock.elapsedRealtime(),System.currentTimeMillis(),channels,cap,
                            interval.getSelectedItemPosition()==1?400:200);
                    linkRecording();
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
                    names[i]=info.saveState()+" · "+info.name+" · "+PerformanceLog.duration(info.duration)+" · "+info.count+" samples · "+Integer.bitCount(info.channels)+" graph channels\n"+info.utc+" · "+info.state.replace('_',' ');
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
    private void chooseStyle(){final String[] items={"GT Theme","Track — minimal performance view","GT Obsidian — dark OEM-plus cockpit"};new AlertDialog.Builder(this).setTitle("Dashboard style").setSingleChoiceItems(items,style,(d,which)->{style=DashboardStyle.clamp(which);getPreferences(MODE_PRIVATE).edit().putInt("style",style).apply();refresh();d.dismiss();}).setNegativeButton("Cancel",null).show();}
    private boolean btPerm(){if(Build.VERSION.SDK_INT>=31&&(checkSelfPermission(Manifest.permission.BLUETOOTH_SCAN)!=PackageManager.PERMISSION_GRANTED||checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT)!=PackageManager.PERMISSION_GRANTED)){requestPermissions(new String[]{Manifest.permission.BLUETOOTH_SCAN,Manifest.permission.BLUETOOTH_CONNECT},PERMISSIONS);return false;}return true;}
    private void showBluetoothTests() {
        BluetoothAttempt.Method[] methods = BluetoothAttempt.Method.values();
        String[] items = new String[methods.length + 4];
        for (int i = 0; i < methods.length; i++) items[i] = methods[i].label;
        items[methods.length + 0] = showSystemBars ? "Use fullscreen" : "Show Android system bars";
        items[methods.length + 1] = "Discovery settle delay · " + settleMs + " ms";
        items[methods.length + 2] = "Bluetooth capability report";
        items[methods.length + 3] = "Kia Bluetooth screen finder";
        new AlertDialog.Builder(this).setTitle("Bluetooth tests")
                .setItems(items,(dialog,index)->{
                    if (index < methods.length) chooseAdapter(methods[index]);
                    else if (index == methods.length) {
                        showSystemBars = !showSystemBars;
                        immersive();
                        notice(showSystemBars ? "Android system bars enabled" : "Fullscreen enabled");
                    } else if (index == methods.length + 1) chooseSettleDelay();
                    else if (index == methods.length + 2) showBluetoothCapabilities();
                    else showStockScreens();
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
                + "\nDiscovery settle delay: " + settleMs + " ms"
                + "\n" + StockScreens.platform(this, bluetooth);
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

    private void chooseAdapter(BluetoothAttempt.Method mode) { chooseAdapter(mode,false); }
    private void chooseAdapter(BluetoothAttempt.Method mode,boolean useSavedPhone) {
        if (session != null || waiting() || picker != null) return;
        method = mode;
        if (demo) { demo = false; setStatus("OFFLINE | Demo ended"); }
        if (bluetooth == null) { setStatus("Bluetooth unavailable on radio"); return; }
        if (!btPerm()) return;
        if (!bluetooth.isEnabled()) {
            if (mode == BluetoothAttempt.Method.WATCH) {
                setStatus("LINK WATCH unavailable | Bluetooth is off");
                return;
            }
            try { startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE),ENABLE_BT); }
            catch (ActivityNotFoundException | SecurityException e) { setStatus("Enable Bluetooth in radio settings"); }
            return;
        }
        discoveryEvents.clear();
        if (mode == BluetoothAttempt.Method.SAVED) {
            String address = getPreferences(MODE_PRIVATE).getString("last_bluetooth_address", "");
            if (BluetoothAdapter.checkBluetoothAddress(address)) selectDevice(bluetooth.getRemoteDevice(address),mode);
            else notice("Select the LX in Advanced once. Then try the saved-device test.");
            return;
        }
        if (useSavedPhone && mode==BluetoothAttempt.Method.RELAY) {
            String address=getPreferences(MODE_PRIVATE).getString(RELAY_ADDRESS,"");
            for (BluetoothDevice device:bluetooth.getBondedDevices()) {
                if (address.equals(device.getAddress()) && "Other adapter".equals(BluetoothAttempt.family(device))) {
                    selectDevice(device,mode);
                    return;
                }
            }
        }
        showPicker(mode);
    }

    private void showPicker(BluetoothAttempt.Method mode) {
        devices.clear();
        for (BluetoothDevice device : bluetooth.getBondedDevices()) {
            if (mode == BluetoothAttempt.Method.RELAY && !"Other adapter".equals(BluetoothAttempt.family(device))) continue;
            if ((mode==BluetoothAttempt.Method.EXPLICIT || mode==BluetoothAttempt.Method.BONDED)
                    && knownPhone(device)) continue;
            if (!lxOnly(mode) || "OBDLink LX".equals(BluetoothAttempt.family(device)))
                devices.put(device.getAddress(),device);
        }
        if (mode == BluetoothAttempt.Method.RELAY && devices.isEmpty()) {
            notice("Pair your phone with Kia, then start GT Performance on the phone");
            return;
        }
        if (lxOnly(mode) && devices.isEmpty()) { notice("Pair the OBDLink LX first"); return; }
        if (mode.pairedOnly() && devices.isEmpty()) { notice("No paired Bluetooth devices"); return; }
        ListView list = new ListView(this);
        rows = new ArrayAdapter<>(this,android.R.layout.simple_list_item_1);
        list.setAdapter(rows);
        list.setOnItemClickListener((parent,view,pos,id)->{
            BluetoothDevice selected = new ArrayList<>(devices.values()).get(pos);
            picker.dismiss();
            if (mode == BluetoothAttempt.Method.PARKED) {
                ComponentName kia = StockScreens.remembered(StockScreens.find(getPackageManager()),
                        getPreferences(MODE_PRIVATE).getString("stock_bt_component", ""));
                AlertDialog.Builder parked = new AlertDialog.Builder(this).setTitle("Parked test - OBDLink LX")
                        .setMessage("Stay parked. After Start, open Kia's Device Connections list within 30 seconds. "
                                + "Leave it open for 95 seconds. One read-only session can run behind it for up to 60 seconds. "
                                + "Return to Setup and tap Disconnect / cancel to stop early.")
                        .setPositiveButton("Start", (d,w) -> { if (foreground && !destroyed) selectDevice(selected,mode); })
                        .setNegativeButton("Cancel",null);
                if (kia != null) parked.setNeutralButton("Start + open Kia screen", (d,w) -> {
                    if (!foreground || destroyed) return;
                    selectDevice(selected,mode);
                    if (attempt != null && attempt.device.equals(selected) && attempt.parkedActive()) openScreen(kia);
                });
                parked.show();
            } else if (mode == BluetoothAttempt.Method.WATCH) chooseWatchState(selected);
            else selectDevice(selected, mode);
        });
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle(mode.label).setView(list).setNegativeButton("Cancel",null);
        if (!mode.pairedOnly()) dialog.setPositiveButton("Scan",null);
        picker = dialog.create();
        picker.setOnDismissListener(d->{
            if (!waiting() && session == null && (status.startsWith("SCAN") || status.startsWith("SELECT"))) {
                if (mode != BluetoothAttempt.Method.WATCH) cancelDiscovery();
                setStatus("OFFLINE | Adapter selection closed");
            }
            picker = null;
            rows = null;
        });
        picker.show();
        if (!mode.pairedOnly()) picker.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(v->scan());
        setStatus(mode == BluetoothAttempt.Method.RELAY ? "SELECT | Start GT Performance on the phone first" :
                mode.pairedOnly() ? "SELECT | Paired adapter" : "SELECT | Paired adapter or Scan");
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
        return phase == BluetoothAttempt.Phase.NEW || phase == BluetoothAttempt.Phase.PAIR || phase == BluetoothAttempt.Phase.INSPECT
                || phase == BluetoothAttempt.Phase.WATCH;
    }

    private void selectDevice(BluetoothDevice d, BluetoothAttempt.Method mode) {
        if (session != null || waiting() || !btPerm()) return;
        if(mode!=BluetoothAttempt.Method.RELAY && mode!=BluetoothAttempt.Method.INSPECT && knownPhone(d)){
            notice("Use Choose phone for the relay. Direct mode is for the LX.");
            return;
        }
        generation.next();
        if(mode==BluetoothAttempt.Method.RELAY){if(!lastWasRelay||!d.equals(lastDevice))forgetReturn();cancelled=false;}else forgetReturn();
        demo = false;
        if (mode != BluetoothAttempt.Method.WATCH) {
            if (mode != BluetoothAttempt.Method.RELAY)
                getPreferences(MODE_PRIVATE).edit().putString("last_bluetooth_address",d.getAddress()).apply();
        }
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
        current.row("app_version","GT Performance radio 0.5.19");
        android.os.PowerManager power=(android.os.PowerManager)getSystemService(POWER_SERVICE);
        if(power!=null)current.row("screen",power.isScreenOn()?"on":"off");
        current.row("environment","Android " + Build.VERSION.RELEASE + " / API " + Build.VERSION.SDK_INT
                + " / system bars=" + showSystemBars + " / window focus=" + hasWindowFocus()
                + " / Bluetooth settings=" + (bluetoothSettings().resolveActivity(getPackageManager()) != null));
        current.row("aosp_pairing_components", pairingComponents());
        // 0.4.5: read-only context. Shows whether a phone holds the hands-free or audio slot at this moment.
        current.row("kia_pairing_components", StockScreens.pairing(getPackageManager()));
        current.row("adapter_profiles", StockScreens.adapterProfiles(bluetooth));
        current.row("bonded_summary", StockScreens.bonded(bluetooth));
        // Every earlier capture was taken within eleven minutes of the radio starting. Record how long it has been on.
        current.row("radio_uptime_s", Long.toString(SystemClock.elapsedRealtime() / 1000));
        current.screen(StockScreens.foreground(this));
        for (String event : discoveryEvents) current.row("before_selection",event);
        discoveryEvents.clear();
        if (mode == BluetoothAttempt.Method.PARKED) {
            if (log == null) {
                current.finish("Parked test cancelled | CSV unavailable");
                advance(current);
                return;
            }
            recordStockScreens(current);
            current.armParked();
            waitForSettings(current);
        } else if (mode == BluetoothAttempt.Method.WATCH) {
            if (log == null) {
                current.finish("Link watch cancelled | CSV unavailable");
                advance(current);
                return;
            }
            recordStockScreens(current);
            current.row("platform_features", StockScreens.features(getPackageManager()));
            current.row("kia_bluetooth", StockScreens.vendor(getPackageManager(), getClassLoader()));
            current.beginWatch(watchState, watchLead);
            watchTick(current);
        } else prepareConnection(current,mode);
    }

    private void waitForSettings(BluetoothAttempt current) {
        if (destroyed || current != attempt || !current.parkedActive()) return;
        current.screen(StockScreens.foreground(this));
        long remaining = current.waitRemaining(SystemClock.elapsedRealtime());
        if (remaining > 0) {
            setStatus("Open Kia Device Connections now | Test in " + ((remaining+999)/1000) + " s");
            handler.postDelayed(() -> waitForSettings(current),Math.min(1000,remaining));
            return;
        }
        current.row("parked_start","Forte foreground=" + foreground + " / focus=" + hasWindowFocus());
        current.row("prestart_cycles",Integer.toString(current.externalCycles(Long.MAX_VALUE)));
        prepareConnection(current,BluetoothAttempt.Method.PARKED);
        parkedScreenTick(current);
    }

    private void parkedScreenTick(BluetoothAttempt current) {
        if (destroyed || current != attempt || !current.parkedActive()) return;
        current.screen(StockScreens.foreground(this));
        handler.postDelayed(() -> parkedScreenTick(current),1000);
    }

    private static boolean lxOnly(BluetoothAttempt.Method mode) {
        return mode == BluetoothAttempt.Method.PARKED || mode == BluetoothAttempt.Method.WATCH;
    }

    // Test G. Listens to what Android reports for the bonded LX. Opens nothing and sends nothing.
    private void chooseWatchState(BluetoothDevice selected) {
        new AlertDialog.Builder(this).setTitle("G · What is the radio doing right now?")
                .setItems(WATCH_STATES,(d,index)->confirmWatch(selected,index))
                .setNegativeButton("Cancel",null).show();
    }

    private void confirmWatch(BluetoothDevice selected, int state) {
        boolean kiaScreen = state == 2;
        long lead = kiaScreen ? BluetoothAttempt.WATCH_SCREEN_LEAD_MS : BluetoothAttempt.WATCH_LEAD_MS;
        ComponentName kia = !kiaScreen ? null : StockScreens.remembered(StockScreens.find(getPackageManager()),
                getPreferences(MODE_PRIVATE).getString("stock_bt_component", ""));
        AlertDialog.Builder dialog = new AlertDialog.Builder(this).setTitle("Link watch - OBDLink LX")
                .setMessage("Stay parked. This test only listens. It opens no connection and sends nothing to the adapter or the car.\n\n"
                        + (kiaScreen ? "After Start you have 30 seconds to reach Kia's Bluetooth Connections list. Leave it open for 90 seconds more, then return here."
                                : "Keep the radio in the state you chose for about 95 seconds.")
                        + "\n\nReturn to Setup and tap Disconnect / cancel to stop early.")
                .setPositiveButton("Start",(d,w)->startWatch(selected,state,lead,null))
                .setNegativeButton("Cancel",null);
        if (kia != null) dialog.setNeutralButton("Start + open Kia screen",(d,w)->startWatch(selected,state,lead,kia));
        dialog.show();
    }

    private void startWatch(BluetoothDevice selected, int state, long lead, ComponentName open) {
        if (!foreground || destroyed) return;
        watchState = WATCH_STATES[state];
        watchLead = lead;
        selectDevice(selected,BluetoothAttempt.Method.WATCH);
        if (open != null && attempt != null && attempt.device.equals(selected) && attempt.watching()) openScreen(open);
    }

    private void watchTick(BluetoothAttempt current) {
        if (destroyed || current != attempt) return;
        if (!current.watching()) { advance(current);return; }
        long now = SystemClock.elapsedRealtime();
        current.screen(StockScreens.foreground(this));
        if (current.watchRemaining(now) == 0) {
            current.finishWatch();
            advance(current);
            // A sleeping adapter and a quiet link look the same from here, so say what to check.
            if (current == attempt && current.outcome().contains("| QUIET |"))
                setStatus(current.outcome() + "  ·  Check the LX: blue light blinking slowly = awake. Lights off = asleep and this result does not count");
            if (!foreground) notice("GT Performance: link watch finished");
            return;
        }
        setStatus(current.watchStatus(now));
        handler.postDelayed(()->watchTick(current),1000);
    }

    private void recordStockScreens(BluetoothAttempt current) {
        List<StockScreens.Entry> found = StockScreens.find(getPackageManager());
        int rows = 0;
        for (StockScreens.Entry entry : found) {
            if (rows++ >= 40) break;
            current.row("stock_bt_activity",entry.row());
        }
        ComponentName kia = StockScreens.remembered(found,getPreferences(MODE_PRIVATE).getString("stock_bt_component", ""));
        current.row("stock_screen_remembered",kia == null ? "none" : kia.flattenToShortString());
    }

    // Lists factory Bluetooth screens and opens one only when the user picks it. View only.
    private void showStockScreens() {
        List<StockScreens.Entry> found = StockScreens.find(getPackageManager());
        final List<StockScreens.Entry> offered = new ArrayList<>();
        StringBuilder listed = new StringBuilder();
        for (StockScreens.Entry entry : found) {
            if (entry.offered) offered.add(entry);
            else if (listed.length() < 1800) listed.append("\n").append(entry.row());
        }
        if (offered.isEmpty()) {
            new AlertDialog.Builder(this).setTitle("Kia Bluetooth screen finder")
                    .setMessage("This radio offers no factory Bluetooth screen that an app may open ("
                            + found.size() + " listed, none open to apps).\n\nUse ccNC > Developer > Status > Open Stock Home, "
                            + "then SETUP > Device Connections > Bluetooth > Bluetooth Connections."
                            + (listed.length() == 0 ? "" : "\n\nListed only:" + listed))
                    .setPositiveButton("Close",null).show();
            return;
        }
        String[] labels = new String[offered.size()];
        for (int i = 0; i < labels.length; i++) labels[i] = offered.get(i).label();
        new AlertDialog.Builder(this).setTitle("Kia screens an app may open (view only)")
                .setItems(labels,(d,index)->confirmStockScreen(offered.get(index)))
                .setNegativeButton("Close",null).show();
    }

    private void confirmStockScreen(StockScreens.Entry entry) {
        ComponentName component = entry.component();
        new AlertDialog.Builder(this).setTitle(entry.simple())
                .setMessage(component.flattenToShortString() + "\n\nThis only opens a factory screen. Do not add, delete, connect or "
                        + "disconnect devices there. Use the radio's back button to return.\n\n"
                        + "Remember it so tests F and G can open it for you?")
                .setPositiveButton("Open and remember",(d,w)->{
                    getPreferences(MODE_PRIVATE).edit().putString("stock_bt_component",component.flattenToString()).apply();
                    openScreen(component);
                })
                .setNeutralButton("Open once",(d,w)->openScreen(component))
                .setNegativeButton("Cancel",null).show();
    }

    private boolean openScreen(ComponentName component) {
        String result = "started";
        try { startActivity(StockScreens.open(component)); }
        catch (RuntimeException e) { result = e.getClass().getSimpleName(); }
        if (attempt != null) attempt.observe("stock_screen_launch",component.flattenToShortString() + " | " + result);
        if (!"started".equals(result)) notice("Kia screen did not open: " + result);
        return "started".equals(result);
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
        current.stream=current.relay();
        stopSensors();shownMode=-1;board.reset();limits=new Alerts();loadBoard();
        if(current.stream&&log!=null){
            final CsvLog target=log;
            sampling=new MotionLog(this,(event,detail)->target.row(SystemClock.elapsedRealtime(),event,"",detail,"",""),true);
            sampling.start(getPreferences(0).getBoolean("motion",false));
        }
        data.liveMode();
        current.handoff();
        closingSerial = false;
        final int token = generation.current();
        setStatus(current.relay() ? "CONNECTING | Phone relay" : "OPENING SERIAL | Bluetooth SPP");
        session = new SerialSession(current, data, new SerialSession.Listener() {
            private boolean autoStarted;
            public void status(String s) {
                runOnUiThread(() -> { if (generation.active(token) && !destroyed && !closingSerial && session!=null) {
                    if(s.startsWith("LIVE")) {
                        forgetReturn();
                        lastDevice=current.device;
                        lastWasRelay=current.relay();
                        SharedPreferences.Editor prefs=getPreferences(MODE_PRIVATE).edit()
                            .putString(LIVE_ADDRESS,lastDevice.getAddress());
                        if(lastWasRelay)prefs.putString(RELAY_ADDRESS,lastDevice.getAddress());
                        prefs.apply();
                    }
                    setStatus(s);
                    if(current.stream&&!autoStarted&&s.startsWith("LIVE")&&!demo){
                        autoStarted=true;
                        if(!getPreferences(MODE_PRIVATE).getString("stopped_drive","").equals(data.driveId)&&!recording()&&canRecord())quickAction();
                    }
                } });
            }
            public void ended(String s) {
                runOnUiThread(() -> {
                    if (generation.active(token) && !destroyed) {
                        stopSensors();nextAttach=SystemClock.elapsedRealtime()+(returning(SystemClock.elapsedRealtime())?1200:6000);finishCallHold("Connection ended");
                        stopRecording("connection_ended");
                        session = null;
                        data = data.offlineCopy();
                        String hint = current.lossHint();
                        if (!closingSerial) setStatus("OFFLINE | " + s + (hint.isEmpty() ? "" : "  ·  " + hint));
                        else refresh();
                        if(!closingSerial && current.relay() && foreground)
                            notice(!cancelled&&tries<3&&returning(SystemClock.elapsedRealtime())?"Rejoining phone relay…":"Wait for Ready on your phone, then tap RELAY.");
                        closingSerial = false;
                        if (!foreground && current.wasParked()) notice("GT Performance: parked test finished");
                    }
                });
            }
        });
        new Thread(session, "GT Performance SPP").start();
        refresh();
    }

    private void disconnect(String message) {
        cancelled=message==null||!(message.contains("Dashboard left")||message.contains("Returned to radio home"));stopSensors();
        if(message!=null&&cancelled)forgetReturn();
        finishCallHold("Disconnected");
        stopRecording("disconnected");
        if (session != null) {
            closingSerial = true;
            session.close();
        } else {
            generation.next();
            if (attempt != null && attempt.watching()) attempt.finishWatch();
            else if (waiting()) attempt.finish(message == null ? "Activity closed" : message);
        }
        data = data.offlineCopy();
        if (message != null) setStatus(message);
    }

    private void exportCsv(){
        new AlertDialog.Builder(this).setTitle("Export diagnostic CSV")
                .setItems(new String[]{"Stop and copy ALL drives + diagnostics to USB","Stop recording and copy drive + diagnostics to USB", "Copy saved diagnostics to USB", "Save latest CSV elsewhere"}, (dialog, item) -> {
                    if(item==0)exportAll();
                    else if(item==1)exportDrive();
                    else if(item==2)exportDiagnosticsToUsb();
                    else exportLatestCsv();
                }).setNegativeButton("Cancel",null).show();
    }
    private boolean exportingAll;
    private void exportAll(){
        if(exportingAll){notice("USB export in progress");return;}
        exportingAll=true;
        final PerformanceLog drive=recorder;
        final CsvLog active=log;
        stopRecording("usb_export");
        notice("Copying all CSVs. Leave the USB inserted.");
        fileWork.execute(()->{
            try{
                if(drive!=null){
                    drive.await(5000);
                    if(!drive.finished()||!drive.error().isEmpty())throw new IOException("Drive did not finish saving. Check History.");
                }
                File[] saved=UsbCsvExport.collect(performanceDir(),new File(getFilesDir(),"logs"));
                exportToUsb(saved,active);
            }catch(InterruptedException e){
                Thread.currentThread().interrupt();showExportResult("USB export interrupted","Try again.");
            }catch(IOException|SecurityException e){showExportResult("USB export failed",e.getMessage());}
            finally{runOnUiThread(()->exportingAll=false);}
        });
    }
    private void exportLatestCsv(){
        if(log!=null){saveElsewhere(log.file(),log);return;}
        fileWork.execute(()->{
            File[] files=new File(getFilesDir(),"logs").listFiles((d,n)->n.endsWith(".csv"));
            if(files!=null)Arrays.sort(files,(a,b)->Long.compare(b.lastModified(),a.lastModified()));
            runOnUiThread(()->{if(destroyed||!foreground)return;if(files==null||files.length==0)notice("No diagnostic CSV yet");else saveElsewhere(files[0],null);});
        });
    }
    private void exportDrive(){
        final PerformanceLog drive=recorder;
        final CsvLog diag=log;
        if(drive==null){notice("No drive recorded this time. Use Logger > History for older drives.");return;}
        if(diag==null || diag!=driveDiagnostics){
            notice("Use Logger > History for a previous drive and export diagnostics separately.");return;
        }
        if(recording()) stopRecording("usb_export");
        fileWork.execute(()->{
            try { drive.await(5000); }
            catch(InterruptedException e){Thread.currentThread().interrupt();}
            if(!drive.finished() || drive.count()==0 || !drive.file.isFile() || !drive.error().isEmpty()){
                showExportResult("Drive unavailable","Check Logger > History. Export diagnostics separately.");return;
            }
            exportToUsb(new File[]{drive.file,diag.file()},diag);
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
            UsbCsvExport.Receipt receipt=new UsbCsvExport.Receipt(files);
            for(File file:files){
                CsvLog openLog=active!=null&&file.equals(active.file())?active:null;
                try{
                    UsbCsvExport.findStick(root);
                    File saved=UsbCsvExport.copy(folder,file.getName(),out->copyExport(file,openLog,out));
                    receipt.saved(file,saved);
                }catch(IOException|SecurityException first){
                    if(receipt.completed()!=0||!folder.getParentFile().equals(root)){
                        receipt.error=String.valueOf(first.getMessage());break;
                    }
                    try{
                        UsbCsvExport.findStick(root);
                        folder=usbAppFolder(root);
                        File saved=UsbCsvExport.copy(folder,file.getName(),out->copyExport(file,openLog,out));
                        receipt.saved(file,saved);
                    }catch(IOException|SecurityException second){receipt.error=String.valueOf(second.getMessage());break;}
                }
            }
            if(receipt.complete())try{
                DriveIndex.write(folder,receipt.snapshots(),false,receipt);
            }catch(IOException|SecurityException indexFailure){
                receipt.error="Could not finish the linked session index: "+indexFailure.getMessage();
            }
            String details=receipt.summary()+"\nFolder: "+folder.getPath();
            if(!receipt.error.isEmpty())details+="\n"+receipt.error;
            boolean receiptSaved=false;
            try{
                UsbCsvExport.findStick(root);
                details+="\nReceipt: "+receipt.write(folder).getName();
                receiptSaved=true;
            }catch(IOException|SecurityException receiptFailure){
                details+="\nReceipt could not be written: "+receiptFailure.getMessage();
            }
            showExportResult(receipt.complete()&&receiptSaved?"USB export complete":"USB export needs attention",details);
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
