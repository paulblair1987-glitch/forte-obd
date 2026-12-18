package com.fortegt.obd;

import android.Manifest;
import android.app.Activity;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothManager;
import android.content.Intent;
import android.content.ContentValues;
import android.provider.MediaStore;
import android.net.Uri;
import java.io.*;
import android.content.pm.PackageManager;
import android.graphics.*;
import android.os.SystemClock;
import android.view.View;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.widget.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

public final class RelayActivity extends Activity {
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final List<BluetoothDevice> devices = new ArrayList<>();
    private Spinner scanner, radio;
    private Button start, stop, vehicle;
    private boolean isForte(){
        return AutoStartPolicy.GT.equals(KiaLink.prefs(this).getString("vehicle",AutoStartPolicy.GT));
    }
    private void vehicleUi(){
        vehicle.setText(isForte()?"Vehicle  /  Forte GT":"Vehicle  /  Other · standard OBD");
        dctOption.setVisibility(isForte()?View.VISIBLE:View.GONE);
        if(!isForte())dctOption.setChecked(false);
    }
    private void chooseVehicle(){
        if(RelayService.running||RelayService.saving()||copying)return;
        new android.app.AlertDialog.Builder(this).setTitle("Vehicle · OBDLink LX")
          .setSingleChoiceItems(new String[]{"Kia Forte GT","Other vehicle · standard OBD only"},isForte()?0:1,(dialog,index)->{
              dialog.dismiss();
              if(RelayService.running||RelayService.saving()||copying||isForte()==(index==0))return;
              dctOption.setChecked(false);
              KiaLink.prefs(this).edit().putBoolean("dct_confirmed_gt",false)
                  .putString("vehicle",index==0?AutoStartPolicy.GT:AutoStartPolicy.OTHER).putInt("tag59",0).apply();
              getPreferences(0).edit().putInt("tag59",0).apply();
              note.setText("");
              tune.setSelection(0);
              vehicleUi();
          }).setNegativeButton("Cancel",null).show();
    }
    private LinearLayout section(LinearLayout parent,String label,boolean open){
        LinearLayout content=new LinearLayout(this);
        content.setOrientation(LinearLayout.VERTICAL);
        Button button=new Button(this);
        button.setAllCaps(false);
        button.setGravity(android.view.Gravity.CENTER_VERTICAL|android.view.Gravity.START);
        button.setPadding(dp(16),dp(8),dp(16),dp(8));
        button.setMinHeight(dp(48));
        button.setText((open?"−   ":"+   ")+label);
        content.setVisibility(open?View.VISIBLE:View.GONE);
        button.setOnClickListener(v->{
            boolean show=content.getVisibility()!=View.VISIBLE;
            content.setVisibility(show?View.VISIBLE:View.GONE);
            button.setText((show?"−   ":"+   ")+label);
        });
        parent.addView(button,-1,-2);parent.addView(content,-1,-2);
        return content;
    }
    private CheckBox dctOption;
    private TextView dctInfo;
    private TextView status, logInfo;
    private Button export;
    private CheckBox gps,group,motion,automatic;
    private Button profileButton,custom,fuel,cleanup;
    private android.widget.EditText note;
    private void fuelLabel(){
        android.content.SharedPreferences p=KiaLink.prefs(this);
        int ref=p.getInt("ratio",1470);
        String name="Custom";
        for(int i=0;i<Profiles.RATIOS.length;i++)if(ref==Profiles.RATIOS[i])name=Profiles.FUELS[i].split(" ")[0];
        fuel.setText((p.getBoolean("afr",true)?"AFR":"Lambda")+"   /   "+name+"   ·   "+Profiles.mix(1.,ref)+"   ▾");
    }
    private void setFuel(int ref,boolean afr){
        if(RelayService.running||!Profiles.validRatio(ref))return;
        KiaLink.prefs(this).edit().putInt("ratio",ref).putBoolean("afr",afr).apply();
        fuelLabel();
    }
    private void chooseFuel(){
        android.content.SharedPreferences p=KiaLink.prefs(this);
        boolean afr=p.getBoolean("afr",true);
        String[] options=java.util.Arrays.copyOf(Profiles.FUELS,5);
        options[4]=afr?"Display lambda instead":"Display AFR instead";
        new android.app.AlertDialog.Builder(this).setTitle("AFR = lambda × fuel reference").setItems(options,(d,i)->{
            if(i==4)setFuel(p.getInt("ratio",1470),!afr);
            else if(i<3)setFuel(Profiles.RATIOS[i],afr);
            else{
                android.widget.EditText input=new android.widget.EditText(this);
                input.setInputType(android.text.InputType.TYPE_CLASS_NUMBER|android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL);
                input.setText(Profiles.mix(1.,p.getInt("ratio",1470)));
                new android.app.AlertDialog.Builder(this).setTitle("Stoichiometric AFR · 5.00 to 25.00").setView(input)
                    .setNegativeButton("Cancel",null).setPositiveButton("Save",(dlg,which)->{
                        try{
                            double x=Double.parseDouble(input.getText().toString().replace(',','.'));
                            if(x>=5&&x<=25){setFuel((int)Math.round(x*100),afr);return;}
                        }catch(NumberFormatException ignored){}
                        Toast.makeText(this,"Reference unchanged. Use 5.00 to 25.00.",Toast.LENGTH_LONG).show();
                    }).show();
            }
        }).show();
    }
    private Spinner tune;
    private TextView signals,linkInfo;
    private String lastLinkText="";
    private void linkStatus(){
        android.content.SharedPreferences p=KiaLink.prefs(this);
        String text=p.getBoolean("armed",false)?"Armed for next Kia connection":"Auto-start off";
        String event=p.getString("event","");
        if(!event.isEmpty())text+="\n"+event;
        if(!text.equals(lastLinkText)){linkInfo.setText(text);lastLinkText=text;}
    }
    private void checkTargets(){
        if(!automatic.isChecked()||!permitted()||devices.isEmpty()||RelayService.running||RelayService.saving())return;
        int a=scanner.getSelectedItemPosition()-1,b=radio.getSelectedItemPosition()-1;
        android.content.SharedPreferences p=KiaLink.prefs(this);
        if(a<0||b<0||a>=devices.size()||b>=devices.size()||
           !devices.get(a).getAddress().equals(p.getString("scanner",""))||
           !devices.get(b).getAddress().equals(p.getString("radio",""))){
            automatic.setChecked(false);
            KiaLink.note(this,"Device changed. Check selections and re-enable.");
        }
    }
    private void armLink(boolean on){
        android.content.SharedPreferences p=KiaLink.prefs(this);
        if(!on){
            p.edit().putBoolean("armed",false).remove("last").apply();
            getSystemService(android.app.NotificationManager.class).cancel(49);
            linkStatus();return;
        }
        int a=scanner.getSelectedItemPosition()-1,b=radio.getSelectedItemPosition()-1;
        try{
            if(permitted()&&a>=0&&b>=0&&a!=b&&a<devices.size()&&b<devices.size()){
                BluetoothDevice lx=devices.get(a),kia=devices.get(b);
                String name=lx.getName();
                if(name!=null&&name.toUpperCase(Locale.US).contains("OBDLINK LX")&&
                   lx.getBondState()==BluetoothDevice.BOND_BONDED&&kia.getBondState()==BluetoothDevice.BOND_BONDED){
                    getPreferences(0).edit().putString("lx",lx.getAddress()).putString("radio",kia.getAddress())
                       .putBoolean("motion",motion.isChecked()).putBoolean("groups",group.isChecked()).apply();
                    p.edit().putString("radio",kia.getAddress()).putString("scanner",lx.getAddress())
                       .putBoolean("group",group.isChecked()).putBoolean("motion",motion.isChecked())
                       .putInt("tag59",tune.getSelectedItemPosition()).putInt("mask",mask).putInt("profile",preset)
                       .putBoolean("armed",true).remove("last").apply();
                    KiaLink.note(this,"Saved. Already connected? Tap Start drive.");
                    linkStatus();return;
                }
            }
        }catch(SecurityException ignored){}
        automatic.setChecked(false);
        p.edit().putBoolean("armed",false).apply();
        KiaLink.note(this,"Select a paired LX and Kia with Nearby devices enabled.");
        linkStatus();
    }
    private int preset,mask;
    private void chooseMode(){
        new android.app.AlertDialog.Builder(this).setTitle("Recording mode · change while parked")
         .setSingleChoiceItems(Profiles.LABEL,preset,(d,i)->{
            d.dismiss();
            ScanLoop linked=RelayService.live;
            if(linked!=null){
                Double mph=linked.data.get(13,SystemClock.elapsedRealtime());
                if(mph==null||mph!=0){Toast.makeText(this,"Park with a valid zero speed to change mode.",Toast.LENGTH_LONG).show();return;}
            }
            preset=i;getPreferences(0).edit().putInt("preset",i).apply();
            getSharedPreferences("kia_link",0).edit().putInt("profile",i).apply();
            ScanLoop l=RelayService.live;if(l!=null)l.data.requested.set(i);
            profileButton.setText("MODE   /   "+Profiles.LABEL[i]);
         }).show();
    }
    private void configureMask(){
        boolean[] checked=new boolean[Profiles.EXTRA.length];
        for(int i=0;i<checked.length;i++)checked[i]=(mask&(1<<i))!=0;
        new android.app.AlertDialog.Builder(this).setTitle("Custom · extras alongside main gauges")
            .setMultiChoiceItems(Profiles.NAMES,checked,(d,i,on)->checked[i]=on)
            .setPositiveButton("Save",(d,w)->{
                ScanLoop active=RelayService.live;
                if(active!=null){
                    Double mph=active.data.get(13,SystemClock.elapsedRealtime());
                    if(mph==null||mph!=0){Toast.makeText(this,"Park with a valid zero speed to edit.",Toast.LENGTH_LONG).show();return;}
                }
                mask=0;for(int i=0;i<checked.length;i++)if(checked[i])mask|=1<<i;
                getPreferences(0).edit().putInt("mask",mask).apply();
                ScanLoop l=RelayService.live;if(l!=null){l.custom=mask;l.data.requested.set(Profiles.CUSTOM);}
                preset=Profiles.CUSTOM;profileButton.setText("MODE   /   Custom");
                getPreferences(0).edit().putInt("preset",preset).apply();
                getSharedPreferences("kia_link",0).edit().putInt("profile",preset).putInt("mask",mask).apply();
            }).setNegativeButton("Cancel",null).show();
    }
    private void tileEditor(){
        int[] a=new int[12];String[] labels=new String[12];
        for(int i=0;i<12;i++){
            a[i]=getSharedPreferences("tiles",0).getInt("t"+i,Tiles.pack(Tiles.DEFAULT[i],0));
            labels[i]=(i+1)+"    "+Tiles.label(Tiles.OPTIONS[a[i]/4])+"   ·   "+Tiles.KINDS[a[i]%4];
        }
        android.app.AlertDialog.Builder dlg=new android.app.AlertDialog.Builder(this);
        dlg.setTitle("Radio layout · My gauges").setItems(labels,(d,i)->{
            String[] opts=new String[Tiles.OPTIONS.length];
            for(int j=0;j<opts.length;j++)opts[j]=Tiles.label(Tiles.OPTIONS[j]);
            new android.app.AlertDialog.Builder(this).setTitle("Tile "+(i+1)).setItems(opts,(o,j)->
                new android.app.AlertDialog.Builder(this).setTitle("Style").setItems(Tiles.KINDS,(k,s)->{
                    getSharedPreferences("tiles",0).edit().putInt("t"+i,j*4+s).apply();tileEditor();
                }).show()).show();
        }).setNegativeButton("Close",null).setPositiveButton("Send to radio",(d,i)->{
            ScanLoop loop=RelayService.live;
            if(loop==null){Toast.makeText(this,"Start a drive first. Layout saved.",Toast.LENGTH_LONG).show();return;}
            Double speed=loop.data.get(13,SystemClock.elapsedRealtime());
            if(speed==null||speed!=0){Toast.makeText(this,"Park with live speed before sending",Toast.LENGTH_LONG).show();return;}
            loop.data.layout=a;
            Toast.makeText(this,"Radio → Setup → Options → Import phone layout",Toast.LENGTH_LONG).show();
        }).show();
    }
    private void shortcuts(LinearLayout body){
        preset=getPreferences(0).getInt("preset",0);mask=getPreferences(0).getInt("mask",15);
        LinearLayout actions=new LinearLayout(this);body.addView(actions);
        profileButton=new Button(this);profileButton.setText("MODE   /   "+Profiles.LABEL[preset]);
        actions.addView(profileButton,new LinearLayout.LayoutParams(0,-2,2));profileButton.setOnClickListener(v->chooseMode());
        custom=new Button(this);custom.setText("Edit custom");actions.addView(custom,new LinearLayout.LayoutParams(0,-2,1.3f));
        custom.setOnClickListener(v->configureMask());
        signals=title(body,"",14);signals.setVisibility(View.GONE);
    }
    private void extras(ScanLoop loop,long now){
        Telemetry t=loop.data;
        if(preset!=t.profile&&t.requested.get()<0){preset=t.profile;profileButton.setText("MODE   /   "+Profiles.LABEL[preset]);}
        StringBuilder b=new StringBuilder();
        if(Profiles.fueling(t.profile))b.append("Target + rail  ").append(loop.railGroup?"paired":"single")
                .append("    Timing  ").append(loop.timingGroup?"grouped":"single");
        MotionLog m=RelayService.motion;
        if(m!=null&&m.enabled>0)b.append("    Motion ").append(m.samples);
        for(int p:Profiles.EXTRA)if(Profiles.cadence(t.profile,p,loop.custom)>0){
            b.append("\n").append(Profiles.name(p)).append("    ").append(Profiles.value(p,t.get(p,now))).append("    ");
            b.append(t.get(p,now)==null?t.state(p,now):num(t.recentHz(p,now),2)+" Hz");
        }
        if(t.get(1,now)!=null||"CONFLICT".equals(loop.readiness))b.append("\nReadiness    ").append(Profiles.readiness(loop.readiness));
        String details=b.toString().trim();
        signals.setVisibility(details.isEmpty()?View.GONE:View.VISIBLE);signals.setText(details);
    }
    private TextView rates;
    private TextView[] nums=new TextView[9];
    private final TextView[] ranges=new TextView[3];
    private static final int[] RANGE_PIDS={Telemetry.RPM,0,Telemetry.SPEED};
    private static final String[] RANGE_NAMES={"RPM","ECU boost PSI","MPH"};
    private boolean wasActive;
    private int dp(int n){return (int)(n*getResources().getDisplayMetrics().density);}
    private void row(LinearLayout parent,int first,String... labels){
        LinearLayout r=new LinearLayout(this);
        parent.addView(r);
        for(int i=0;i<labels.length;i++){
            LinearLayout tile=new LinearLayout(this);tile.setOrientation(LinearLayout.VERTICAL);
            tile.setPadding(dp(9),dp(8),dp(6),dp(8));
            android.graphics.drawable.GradientDrawable bg=new android.graphics.drawable.GradientDrawable();
            bg.setCornerRadius(dp(12));bg.setColor(0xff191d32);bg.setStroke(dp(1),0xff343b58);
            tile.setBackground(bg);
            LinearLayout.LayoutParams box=new LinearLayout.LayoutParams(0,-2,1);box.setMargins(dp(2),dp(2),dp(2),dp(2));
            r.addView(tile,box);
            TextView tag=title(tile,labels[i],11);tag.setPadding(0,0,0,0);tag.setTextColor(0xffb4c5df);
            TextView v=nums[first+i]=title(tile,"—",first==0?29:21);
            v.setPadding(0,dp(3),0,0);v.setSingleLine(true);
            v.setTypeface(Typeface.DEFAULT_BOLD);v.setTextColor(i==1?0xffff649b:0xff63f4f3);
            if(first==0){
                TextView range=ranges[i]=title(tile,"MIN —   MAX —",10);
                range.setPadding(0,dp(4),0,0);range.setTextColor(0xffb4c5df);
            }
        }
    }
    private void showRanges(Telemetry data){
        for(int i=0;i<ranges.length;i++){
            String range=data==null?"MIN —   MAX —":Profiles.labelledRange(data,RANGE_PIDS[i]);
            ranges[i].setText(range);
            ranges[i].setContentDescription(RANGE_NAMES[i]+" session min and max: "+range);
        }
    }
    private String num(Double v,int decimals){return v==null?"—":String.format(Locale.US,"%."+decimals+"f",v);}
    private void display(){
        ScanLoop loop=RelayService.live;
        SensorBus bus=RelayService.sensors;DriveLog log=RelayService.drive;
        if(loop==null||bus==null||log==null){
            dctInfo.setVisibility(View.GONE);
            if(wasActive){signals.setVisibility(View.GONE);for(TextView v:nums)v.setText("—");showRanges(null);rates.setText("Drive ended");wasActive=false;}
            return;
        }
        wasActive=true;
        long n=SystemClock.elapsedRealtime();Telemetry t=loop.data;
        Dct.Sample d=t.transmission(n);
        dctInfo.setVisibility(t.dctState.isEmpty()?View.GONE:View.VISIBLE);
        if(d==null)dctInfo.setText("DCT   /   "+("TCM live".equals(t.dctState)?"Waiting for a fresh sample":t.dctState));
        else dctInfo.setText(String.format(Locale.US,"TCM  %s   ·   Next %s   ·   %s   ·   %d ms\nC1   %+.1f rpm   /   %s °F\nC2   %+.1f rpm   /   %s °F\nTemperatures provisional · %s",
                Dct.gear(d.current),Dct.gear(d.next),t.dctRate(n),n-d.time,d.odd,d.degrees(1),d.even,d.degrees(2),t.dctState));
        extras(loop,n);Double[] values={t.get(12,n),t.boost(n),t.get(13,n),t.get(5,n),t.get(15,n),bus.read(SensorBus.Channel.GPS_MPH,n)};
        for(int i=0;i<6;i++)nums[i].setText(num(values[i],i==1||i==5?1:0));
        showRanges(t);
        int ref=t.showAfr?t.ratio:0;
        nums[6].setText(Profiles.mix(t.get(52,n),ref));
        nums[7].setText(Profiles.mix(t.get(68,n),ref));
        nums[8].setText(num(t.get(35,n),0));
        long sec=(n-log.start)/1000;
        rates.setText(String.format(Locale.US,"%02d:%02d  ·  %s  ·  RPM / MAP / MPH Hz (8 s)\n%.1f  /  %.1f  /  %.1f     •     GPS avg %s\nRPM age %s   ·   MAP age %s",
            sec/60,sec%60,loop.mode,t.recentHz(12,n),t.recentHz(11,n),t.recentHz(13,n),
            !RelayService.gpsOn?"off":values[5]==null?"waiting":num(bus.gpsHz(),1)+" Hz",
            values[0]==null?"—":t.age(12,n)+" ms",values[1]==null?"—":t.age(11,n)+" ms"));
        for(int k=0;k<2;k++){
            Double lambda=t.get(k==0?52:68,n);
            nums[6+k].setTextColor(lambda==null?0xff9aa4b8:Profiles.excursion(lambda)?0xffffc459:k==0?0xff63f4f3:0xffff649b);
        }
        if(Profiles.fueling(t.profile)||t.profile==Profiles.CUSTOM){
            rates.append("\nMeasured "+t.fuelState(52,n)+"  ·  Target "+t.fuelState(68,n)+"\nRail "+t.fuelState(35,n));
            if(Profiles.excursion(t.get(52,n))||Profiles.excursion(t.get(68,n)))rates.append("  ·  Review λ outside 0.70–1.20");
        }
    }
    private CheckBox option(LinearLayout body,String label,boolean checked){
        CheckBox c=new CheckBox(this);c.setText(label);c.setChecked(checked);c.setMinHeight(dp(48));body.addView(c,-1,-2);return c;
    }
    private DriveLog reported,autoAttempt;
    private boolean copying;
    private android.app.AlertDialog replayDialog;
    private final Runnable refresh = new Runnable() {
        @Override public void run() {
            linkStatus();
            status.setText(RelayService.message);
            status.setTextColor(RelayService.message.startsWith("Live")?0xff52e7ec:RelayService.running?0xffffc278:0xfff1effc);
            boolean active = RelayService.running;
            if(active && replayDialog!=null)replayDialog.dismiss();
            boolean saving=RelayService.saving();
            start.setEnabled(!active && !saving && !copying && !RelayService.restartBlocked);
            fuel.setEnabled(!active);note.setEnabled(!active);
            vehicle.setEnabled(start.isEnabled());
            dctOption.setEnabled(start.isEnabled() && isForte());
            export.setEnabled(!active && !saving && !copying);
            display();
            gps.setEnabled(!active);group.setEnabled(!active);
            tune.setEnabled(!active);motion.setEnabled(!active);
            custom.setEnabled(!active||RelayService.live!=null);
            profileButton.setEnabled(custom.isEnabled());
            DriveLog d=RelayService.drive;
            cleanup.setVisibility(d!=null&&!d.error.isEmpty()&&!active&&!saving&&!copying?View.VISIBLE:View.GONE);
            if(!copying){
                if(d!=null&&!d.error.isEmpty()){
                    logInfo.setText(d.error+"  ·  "+d.dropped+" dropped");
                    if(!active&&!saving&&reported!=d&&!isFinishing()){
                        reported=d;
                        new android.app.AlertDialog.Builder(RelayActivity.this).setTitle("Recording interrupted")
                            .setMessage(d.error+" Export any saved data before deleting a drive.")
                            .setPositiveButton("Manage logs",(dialog,i)->storage()).setNegativeButton("Close",null).show();
                    }
                }
                else if(saving || (active && RelayService.message.startsWith("Finishing")))
                    logInfo.setText("Saving drive…");
                else if(active && d!=null)logInfo.setText("Recording locally  •  "+d.dropped+" dropped");
                else if(logInfo.getText().toString().startsWith("Recording") ||
                        logInfo.getText().toString().startsWith("Saving"))
                    logInfo.setText("Drive saved locally. Export when parked.");
            }
            if(!active&&!saving&&!copying&&d!=null&&d!=autoAttempt&&d.error.isEmpty()){
                autoAttempt=d;
                if(getPreferences(0).getBoolean("auto_zip",false))exportSelected(d.folder(),null);
            }
            stop.setEnabled(active&&!RelayService.message.startsWith("Finishing"));
            radio.setEnabled(!active);
            scanner.setEnabled(!active);
            handler.postDelayed(this, 150);
        }
    };

    @Override protected void onCreate(Bundle state) {
        super.onCreate(state);
        ScrollView scroll = new ScrollView(this);
        scroll.setBackgroundColor(0xff101522);
        LinearLayout body = new LinearLayout(this);
        body.setOrientation(LinearLayout.VERTICAL);
        int gap = (int)(24 * getResources().getDisplayMetrics().density);
        body.setPadding(gap, gap * 2, gap, gap * 2);
        scroll.addView(body);
        LinearLayout top=new LinearLayout(this);body.addView(top);
        top.setGravity(android.view.Gravity.CENTER_VERTICAL);
        View emblem=new View(this){
            private final AndroidBadge gt=new AndroidBadge();
            @Override protected void onDraw(Canvas canvas){
                float width=Math.min(dp(198),Math.min(getWidth(),getHeight()*6f));
                gt.draw(canvas,0,(getHeight()-width/6f)/2f,width);
            }
        };
        emblem.setContentDescription("GT");
        top.addView(emblem,new LinearLayout.LayoutParams(0,dp(36),1));
        status=title(body,"",17);status.setTextColor(0xff52e7ec);
        dctInfo=title(body,"",15);
        dctInfo.setTextColor(0xff75efdb);
        dctInfo.setVisibility(View.GONE);
        row(body,0,"RPM","ECU PSI","MPH");
        row(body,3,"COOLANT °F","INTAKE °F","GPS MPH");
        row(body,6,"MEASURED","TARGET","RAIL PSI");
        fuel=new Button(this);fuel.setAllCaps(false);fuelLabel();body.addView(fuel,-1,-2);
        fuel.setOnClickListener(v->chooseFuel());
        shortcuts(body);
        rates=title(body,"GT Performance 0.5.19   ·   Close other scanner apps first.",14);
        rates.setTextColor(0xffc8cce1);
        vehicle=new Button(this);vehicle.setAllCaps(false);
        vehicle.setOnClickListener(v->chooseVehicle());body.addView(vehicle,-1,-2);
        dctOption=option(body,"7-DCT · start in Park",isForte()&&KiaLink.prefs(this).getBoolean("dct_confirmed_gt",false));
        vehicleUi();
        dctOption.setOnCheckedChangeListener((box,on)->{
            if(!on){KiaLink.prefs(this).edit().putBoolean("dct_confirmed_gt",false).apply();return;}
            if(!isForte()||RelayService.running){box.setChecked(false);return;}
            new android.app.AlertDialog.Builder(this)
              .setTitle("Forte GT 7-DCT · 0.5.19")
              .setMessage("For this 2023 Forte GT and OBDLink LX only. Start in Park at idle. Read-only transmission data is available on manual and Kia link starts. Turn this off before changing cars.")
              .setPositiveButton("Enable",(d,w)->{
                  if(isForte()&&!RelayService.running&&box.isChecked())
                      KiaLink.prefs(this).edit().putBoolean("dct_confirmed_gt",true).apply();
                  else box.setChecked(false);
              })
              .setNegativeButton("Cancel",(d,w)->box.setChecked(false))
              .setOnCancelListener(d->box.setChecked(false)).show();
        });
        LinearLayout controls = new LinearLayout(this);
        body.addView(controls);
        start = new Button(this);
        start.setText("Start drive");
        start.setTextColor(0xff0b1523);
        start.setBackgroundColor(0xff52e7ec);
        start.setOnClickListener(v -> startRelay(dctOption.isChecked()));
        controls.addView(start,new LinearLayout.LayoutParams(0,-2,1));
        stop = new Button(this);
        stop.setText("End drive");
        stop.setOnClickListener(v -> startService(new Intent(this, RelayService.class).setAction("stop")));
        controls.addView(stop,new LinearLayout.LayoutParams(0,-2,1));
        logInfo=title(body,"Auto log  ·  "+DriveLog.BUDGET_LABEL+" drive budget  ·  No auto-delete",15);
        export=new Button(this);
        export.setText("Export logs to Downloads");
        export.setOnClickListener(v -> exportLogs());
        cleanup=new Button(this);cleanup.setText("Manage logs");cleanup.setVisibility(View.GONE);body.addView(cleanup);
        cleanup.setOnClickListener(v->storage());
        body.addView(export);
        CheckBox autoZip=option(body,"Auto-export next completed drives to Downloads · when app is open",getPreferences(0).getBoolean("auto_zip",false));
        autoZip.setOnCheckedChangeListener((v,on)->getPreferences(0).edit().putBoolean("auto_zip",on).apply());
        body.removeView(signals);
        body.addView(signals);
        Button history=new Button(this);history.setText("Drive history  /  Replay & compare");body.addView(history);
        history.setOnClickListener(v->history());
        Button leaderboard=new Button(this);leaderboard.setText("Share latest run on Whiskey Six");body.addView(leaderboard);
        leaderboard.setOnClickListener(v->openLeaderboard());
        LinearLayout devicesPanel=section(body,"Scanner & display",getPreferences(0).getString("lx","").isEmpty()||!permitted());
        title(devicesPanel,"Scanner",15);
        scanner = new Spinner(this);
        devicesPanel.addView(scanner, -1, gap * 2);
        title(devicesPanel, "Kia display  /  optional", 15);
        radio = new Spinner(this);
        devicesPanel.addView(radio, -1, gap * 2);
        LinearLayout logging=section(body,"Logging & sensors",false);
        group=option(logging,"Check faster reads at idle",getPreferences(0).getBoolean("groups",true));
        gps=option(logging,"GPS speed + accuracy  ·  No route or altitude",getPreferences(0).getBoolean("gps",false)&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==0);
        gps.setOnCheckedChangeListener((button,on)->{
            if(on&&checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)!=0)
                requestPermissions(new String[]{Manifest.permission.ACCESS_COARSE_LOCATION,Manifest.permission.ACCESS_FINE_LOCATION},2);
        });
        motion=option(logging,"Log motion sensors · extra storage",getPreferences(0).getBoolean("motion",false));
        automatic=option(devicesPanel,"Auto-start on Kia link · no GPS",getSharedPreferences("kia_link",0).getBoolean("armed",false));
        if(android.os.Build.VERSION.SDK_INT>=33&&checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS)!=0){
            Button notify=new Button(this);notify.setText("Enable drive notification");devicesPanel.addView(notify);
            notify.setOnClickListener(v->requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS},3));
        }
        linkInfo=title(devicesPanel,"",14);
        automatic.setOnCheckedChangeListener((v,on)->armLink(on));
        group.setOnCheckedChangeListener((v,on)->{
            getPreferences(0).edit().putBoolean("groups",on).apply();
            KiaLink.prefs(this).edit().putBoolean("group",on).apply();
        });
        motion.setOnCheckedChangeListener((v,on)->{
            getPreferences(0).edit().putBoolean("motion",on).apply();
            KiaLink.prefs(this).edit().putBoolean("motion",on).apply();
        });
        AdapterView.OnItemSelectedListener targets=new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,android.view.View view,int i,long id){checkTargets();}
            public void onNothingSelected(AdapterView<?> parent){}
        };
        scanner.setOnItemSelectedListener(targets);radio.setOnItemSelectedListener(targets);
        Button settings = new Button(this);
        settings.setText("Bluetooth settings");
        settings.setOnClickListener(v -> startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS)));
        devicesPanel.addView(settings);
        setContentView(scroll);
        getWindow().getDecorView().setOnApplyWindowInsetsListener((v,insets)->{
            android.graphics.Insets bars=insets.getInsets(android.view.WindowInsets.Type.systemBars());
            body.setPadding(gap,gap+bars.top,gap,gap+bars.bottom);return insets;
        });
        title(logging,"Drive tag · for your log only",15);
        tune=new Spinner(this);tune.setAdapter(new ArrayAdapter<>(this,android.R.layout.simple_spinner_dropdown_item,Profiles.TAGS));
        tune.setSelection(getPreferences(0).getInt("tag59",0));logging.addView(tune,-1,dp(48));
        tune.setOnItemSelectedListener(new AdapterView.OnItemSelectedListener(){
            public void onItemSelected(AdapterView<?> parent,android.view.View v,int i,long id){
                getPreferences(0).edit().putInt("tag59",i).apply();
                KiaLink.prefs(RelayActivity.this).edit().putInt("tag59",i).apply();
            }
            public void onNothingSelected(AdapterView<?> parent){}
        });
        note=new android.widget.EditText(this);note.setSingleLine(true);
        note.setHint("Optional setup note · saved with exports");note.setTextColor(0xffedf2ff);note.setHintTextColor(0xffa4acc4);
        note.setFilters(new android.text.InputFilter[]{new android.text.InputFilter.LengthFilter(60)});
        note.setText(KiaLink.prefs(this).getString("note",""));logging.addView(note,-1,-2);
        note.addTextChangedListener(new android.text.TextWatcher(){
            public void beforeTextChanged(CharSequence s,int a,int b,int c){}
            public void onTextChanged(CharSequence s,int a,int b,int c){}
            public void afterTextChanged(android.text.Editable s){
                KiaLink.prefs(RelayActivity.this).edit().putString("note",Profiles.note(s.toString())).apply();
            }
        });
        Button power=new Button(this);power.setText("App battery settings");logging.addView(power);
        power.setOnClickListener(v->{try{startActivity(new Intent(android.provider.Settings.ACTION_APPLICATION_DETAILS_SETTINGS,Uri.parse("package:"+getPackageName())));}
            catch(RuntimeException e){Toast.makeText(this,"Open Settings → Apps → GT Performance",Toast.LENGTH_LONG).show();}});
        title(logging,"If recording pauses with the screen off, check Battery → Unrestricted. May increase battery use.",14);
        Button info=new Button(this);info.setText("Sensor inventory");logging.addView(info);
        info.setOnClickListener(v->new android.app.AlertDialog.Builder(this).setMessage(MotionLog.inventory(this)).setPositiveButton("Close",null).show());
        LinearLayout tools=section(body,"Dashboard & storage",false);
        Button edit=new Button(this);edit.setText("Radio layout");tools.addView(edit);edit.setOnClickListener(v->tileEditor());
        Button storage=new Button(this);storage.setText("Manage local drive logs");tools.addView(storage);
        storage.setOnClickListener(v->storage());
        if (!permitted()) ask();
    }

    private void storage(){
        if(copying||RelayService.running||RelayService.saving()){
            Toast.makeText(this,"Finish the drive and export first",Toast.LENGTH_SHORT).show();return;
        }
        File root=new File(getFilesDir(),"drives");
        new Thread(()->{
            File[] saved=DriveLog.sessions(root);
            String[] names=new String[saved.length];
            for(int i=0;i<saved.length;i++){
                long size=0;
                for(File part:DriveLog.parts(saved[i]))size+=part.length();
                names[i]=android.text.format.DateFormat.format("MMM d, yyyy  h:mm:ss a",
                    Long.parseLong(saved[i].getName().split("-")[1]))+String.format(Locale.US,"  ·  %.2f MiB",size/1048576.);
            }
            String used=String.format(Locale.US,"Drive logs  ·  %.1f MiB / %s",DriveLog.usage(root)/1048576.,DriveLog.BUDGET_LABEL);
            runOnUiThread(()->{
                if(isDestroyed()||isFinishing())return;
                new android.app.AlertDialog.Builder(this).setTitle(used)
                    .setItems(names,(dialog,i)->new android.app.AlertDialog.Builder(this)
                    .setTitle("Delete this local drive?")
                    .setMessage(names[i]+"\nExport first if needed. Deletion is permanent. Downloads will stay intact.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Delete",(d,w)->{
                        if(copying||RelayService.running||RelayService.saving())return;
                        copying=true;
                        new Thread(()->{
                            File dir=saved[i];
                            boolean ok=true;
                            for(File part:DriveLog.parts(dir))ok&=part.delete();
                            final boolean removed=ok&&dir.delete();
                            runOnUiThread(()->{copying=false;if(!isFinishing()&&!isDestroyed())
                                logInfo.setText(removed?"Local drive deleted":"Could not remove all files. Check storage.");});
                        },"Forte remove selected drive").start();
                    }).show()).setNegativeButton("Close",null).show();
            });
        },"Forte storage").start();
    }
    private void openLeaderboard(){
        if(copying||RelayService.running||RelayService.saving()){
            Toast.makeText(this,"End drive before sharing",Toast.LENGTH_SHORT).show();return;
        }
        File[] drives=DriveLog.exportable(DriveLog.sessions(new File(getFilesDir(),"drives")));
        if(drives.length==0){Toast.makeText(this,"No drives saved",Toast.LENGTH_SHORT).show();return;}
        copying=true;
        new Thread(()->{
            String payload=null;
            try{
                DriveMetrics metrics=DriveMetrics.analyze(DriveLog.parts(drives[0]),null);
                java.util.Map<String,Double> peaks=metrics.leaderboardPeaks();
                if(!peaks.isEmpty())payload=new org.json.JSONObject(peaks).toString();
            }catch(IOException error){android.util.Log.w("GTPerformance","Could not read latest drive",error);}
            String draft=payload;
            runOnUiThread(()->{
                copying=false;
                if(isFinishing()||isDestroyed()||RelayService.running||RelayService.saving())return;
                if(draft==null){
                    Toast.makeText(this,"No eligible readings in the latest completed drive",Toast.LENGTH_LONG).show();
                    return;
                }
                new android.app.AlertDialog.Builder(this).setTitle("Review latest run on Whiskey Six")
                    .setMessage("The browser opens with the calculated speed, boost, RPM and estimated power, when available. It leaves out the raw log, location and drive time. Review the numbers before you publish.")
                    .setNegativeButton("Cancel",null).setPositiveButton("Review on website",(dialog,which)->{
                        if(RelayService.running||RelayService.saving())return;
                        Uri url=Uri.parse("https://whiskey6.xyz/gt-performance/#run-data="+Uri.encode(draft));
                        try{startActivity(new Intent(Intent.ACTION_VIEW,url));}
                        catch(android.content.ActivityNotFoundException error){
                            Toast.makeText(this,"No browser available",Toast.LENGTH_LONG).show();
                        }
                    }).show();
            });
        },"Leaderboard drive review").start();
    }
    private void history(){
        if(copying||RelayService.running||RelayService.saving()){Toast.makeText(this,"End drive before review",Toast.LENGTH_SHORT).show();return;}
        File[] drives=DriveLog.sessions(new File(getFilesDir(),"drives"));
        if(drives.length==0){Toast.makeText(this,"No drives saved",Toast.LENGTH_SHORT).show();return;}
        String[] dates=new String[drives.length];boolean[] take=new boolean[drives.length];
        for(int i=0;i<drives.length;i++)dates[i]=""+android.text.format.DateFormat.format("MMM d   h:mm:ss a",Long.parseLong(drives[i].getName().split("-")[1]));
        new android.app.AlertDialog.Builder(this).setTitle("Select one or two drives")
            .setMultiChoiceItems(dates,take,(d,i,v)->take[i]=v).setPositiveButton("Review",(d,w)->{
                int total=0;for(boolean on:take)if(on)total++;
                if(total<1||total>2){Toast.makeText(this,"Select one or two",Toast.LENGTH_SHORT).show();return;}
                if(copying||RelayService.running||RelayService.saving())return;
                copying=true;
                new Thread(()->{
                    String page=null;
                    String shareText="";
                    try{
                        String[] encoded={"",""};
                        int slot=0;
                        StringBuilder overview=new StringBuilder("GT Performance drive summary");
                        for(int i=0;i<take.length;i++)if(take[i]){
                            DriveReplayCapture csv=new DriveReplayCapture();
                            DriveMetrics metrics=DriveMetrics.analyze(DriveLog.parts(drives[i]),csv);
                            overview.append("\n\nDrive ").append(slot+1).append("\n").append(metrics.shareOverview());
                            encoded[slot++]=android.util.Base64.encodeToString(csv.bytes(),android.util.Base64.NO_WRAP);
                        }
                        page=DriveLab.HTML.replace("/*GT_SAVED_DRIVES*/ null",
                            "[\""+encoded[0]+"\",\""+encoded[1]+"\"]");
                        shareText=overview.toString();
                    }catch(IOException err){
                        android.util.Log.w("GTPerformance","Saved replay unavailable",err);
                    }
                    final String ready=page, share=shareText;
                    runOnUiThread(()->{
                        copying=false;
                        if(isFinishing()||isDestroyed()||RelayService.running||RelayService.saving())return;
                        if(ready==null){Toast.makeText(this,"Cannot open this replay. You can still export the original drive ZIP.",Toast.LENGTH_LONG).show();return;}
                        showReplay(ready,share);
                    });
                },"Saved drives").start();
            }).setNegativeButton("Cancel",null).show();
    }
    private void showReplay(String html,String share){
        android.webkit.WebView view=new android.webkit.WebView(this);
        android.webkit.WebSettings options=view.getSettings();
        options.setJavaScriptEnabled(true);
        options.setAllowFileAccess(false);
        options.setAllowContentAccess(false);
        options.setBlockNetworkLoads(true);
        view.setWebViewClient(new android.webkit.WebViewClient(){
            @Override public boolean shouldOverrideUrlLoading(android.webkit.WebView v,android.webkit.WebResourceRequest request){
                return true;
            }
        });
        view.loadDataWithBaseURL(null,html,"text/html","UTF-8",null);
        android.app.AlertDialog dialog=new android.app.AlertDialog.Builder(this).setTitle("Saved drive replay")
            .setView(view).setNeutralButton("Share summary",null).setPositiveButton("Close",null).create();
        replayDialog=dialog;
        dialog.setOnDismissListener(d->{replayDialog=null;view.stopLoading();view.destroy();});
        dialog.show();
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).setOnClickListener(v->{
            if(RelayService.running||RelayService.saving())return;
            new android.app.AlertDialog.Builder(this).setTitle("Preview share summary")
                .setMessage(share+"\n\nIncludes the measurements above. Omits drive dates, routes, notes, tags and raw logs.")
                .setNegativeButton("Cancel",null).setPositiveButton("Choose app",(d,w)->{
                    if(RelayService.running||RelayService.saving())return;
                    Intent intent=new Intent(Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(Intent.EXTRA_TEXT,share);
                    startActivity(Intent.createChooser(intent,"Share drive summary"));
                }).show();
        });
    }
    private void exportLogs(){
        File[] sessions=DriveLog.exportable(DriveLog.sessions(new File(getFilesDir(),"drives")));
        boolean archived=ArchivedLogs.available(new File(getFilesDir(),"relay-logs"));
        if(sessions.length==0 && !archived){
            Toast.makeText(this,"No saved drives to export yet.",Toast.LENGTH_SHORT).show();
            return;
        }
        String[] choices=new String[sessions.length+(archived?1:0)+(sessions.length>0?1:0)];
        for(int i=0;i<sessions.length;i++){
            long date=Long.parseLong(sessions[i].getName().split("-")[1]);
            choices[i]=(i==0?"Latest  ·  ":"")+android.text.format.DateFormat.format("MMM d, yyyy   h:mm:ss a",date);
        }
        if(sessions.length>0)choices[sessions.length]="All saved drives ("+sessions.length+") · one ZIP";
        if(archived)choices[choices.length-1]="Archived relay logs";
        new android.app.AlertDialog.Builder(this).setTitle("Export drives").setItems(choices,
            (dialog,i)->exportSelected(i<sessions.length?sessions[i]:null,
                sessions.length>0&&i==sessions.length?sessions:null)).show();
    }
    private static String signature(File dir)throws Exception{
        java.security.MessageDigest hash=java.security.MessageDigest.getInstance("SHA-256");
        hash.update(("0.5.11/"+dir.getName()).getBytes("UTF-8"));
        byte[] buffer=new byte[16384];
        for(File file:DriveLog.parts(dir)){
            hash.update(("/"+file.getName()+"/"+file.length()+"/").getBytes("UTF-8"));
            try(InputStream in=new FileInputStream(file)){
                int read;while((read=in.read(buffer))!=-1)hash.update(buffer,0,read);
            }
        }
        return new java.math.BigInteger(1,hash.digest()).toString(16);
    }
    private void exportSelected(File selected,File[] batch){
        if(copying || RelayService.running || RelayService.saving())return;
        copying=true;
        logInfo.setText("Exporting…");
        new Thread(()->{
            Uri uri=null;
            long exported=System.currentTimeMillis(),date=exported;
            if(selected!=null)try{date=Long.parseLong(selected.getName().split("-")[1]);}catch(RuntimeException ignored){}
            String name="GT-Performance-"+(batch!=null?"All-":selected==null?"Archive-":"")+new java.text.SimpleDateFormat("yyyy-MM-dd_HH-mm-ss",Locale.US).format(new java.util.Date(date))+"-"+(exported%1000000)+".zip";
            String result;
            try{
                String fingerprint=selected==null?null:signature(selected);
                android.content.SharedPreferences prefs=getPreferences(0);
                String previous=fingerprint==null?null:prefs.getString("zip_"+fingerprint,null);
                if(previous!=null){
                    Uri old=Uri.parse(previous);
                    try(android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(old,"r")){
                        if(fd!=null&&fd.getStatSize()>0&&fd.getStatSize()==prefs.getLong("size_"+fingerprint,-1)){
                            runOnUiThread(()->{copying=false;if(!isDestroyed())logInfo.setText("Already in Downloads / "+prefs.getString("name_"+fingerprint,"GT Performance"));});
                            return;
                        }
                    }catch(IOException|SecurityException deleted){/* publish a new copy */}
                }
                ContentValues values=new ContentValues();
                values.put(MediaStore.Downloads.DISPLAY_NAME,name);
                values.put(MediaStore.Downloads.MIME_TYPE,"application/zip");
                values.put(MediaStore.Downloads.IS_PENDING,1);
                uri=getContentResolver().insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI,values);
                if(uri==null)throw new IOException();
                try(OutputStream dest=getContentResolver().openOutputStream(uri)){
                    if(dest==null)throw new IOException();
                    if(batch!=null)DriveLog.zipAll(batch,dest);else if(selected!=null)DriveLog.zip(selected,dest);else ArchivedLogs.zip(new File(getFilesDir(),"relay-logs"),dest);
                }
                values.clear();
                values.put(MediaStore.Downloads.IS_PENDING,0);
                if(getContentResolver().update(uri,values,null,null)!=1)throw new IOException();
                if(fingerprint!=null){
                    try(android.os.ParcelFileDescriptor fd=getContentResolver().openFileDescriptor(uri,"r")){
                        if(fd!=null&&fd.getStatSize()>0)prefs.edit().putString("zip_"+fingerprint,uri.toString())
                            .putLong("size_"+fingerprint,fd.getStatSize()).putString("name_"+fingerprint,name).apply();
                    }catch(IOException|RuntimeException ignored){}
                }
                result="Saved to Downloads / "+name;
            }catch(Exception e){
                if(uri!=null)try{getContentResolver().delete(uri,null,null);}catch(RuntimeException ignored){}
                result="No logs exported. Check the saved drive and free space.";
            }
            final String text=result;
            runOnUiThread(()->{copying=false;if(!isDestroyed())logInfo.setText(text);});
        },"Relay export").start();
    }

    private TextView title(LinearLayout parent, String text, int size) {
        TextView view = new TextView(this);
        view.setText(text);
        view.setTextSize(size);
        view.setTextColor(0xffedf4ff);
        view.setPadding(0, dp(9), 0, dp(5));
        parent.addView(view);
        return view;
    }

    private boolean permitted() {
        return checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    private void ask() {
        String[] permissions = Build.VERSION.SDK_INT >= 33
                ? new String[]{Manifest.permission.BLUETOOTH_CONNECT, Manifest.permission.POST_NOTIFICATIONS}
                : new String[]{Manifest.permission.BLUETOOTH_CONNECT};
        requestPermissions(permissions, 1);
    }

    @Override protected void onResume() {
        super.onResume();
        if(!RelayService.running&&scanner.getAdapter()!=null&&permitted()){
            int a=scanner.getSelectedItemPosition()-1,b=radio.getSelectedItemPosition()-1;
            if(a>=0&&a<devices.size())getPreferences(0).edit().putString("lx",devices.get(a).getAddress())
               .putString("radio",b>=0&&b<devices.size()?devices.get(b).getAddress():"").apply();
        }
        populate();
        handler.post(refresh);
    }

    @Override protected void onPause() {
        if(replayDialog!=null)replayDialog.dismiss();
        handler.removeCallbacks(refresh);
        super.onPause();
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] results) {
        super.onRequestPermissionsResult(code, permissions, results);
        if(code==2){gps.setChecked(checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION)==0);return;}
        populate();
    }

    private void populate() {
        if (!permitted()) {
            RelayService.message = "Allow Nearby devices to see paired devices.";
            return;
        }
        BluetoothAdapter adapter = getSystemService(BluetoothManager.class).getAdapter();
        devices.clear();
        List<String> names = new ArrayList<>();
        names.add("Choose a paired device");
        if (adapter != null && adapter.isEnabled()) devices.addAll(adapter.getBondedDevices());
        int lx = 0, kia = 0;
        for (BluetoothDevice d : devices) {
            String name = d.getName() == null ? "Unnamed" : d.getName();
            names.add(name + "  ·  " + d.getAddress().substring(12));
            if (lx==0 && name.toUpperCase(Locale.US).contains("OBDLINK LX")) lx = names.size() - 1;
            if (d.getAddress().equals(getPreferences(0).getString("radio", ""))) kia = names.size() - 1;
            if (d.getAddress().equals(getPreferences(0).getString("lx", ""))) lx = names.size() - 1;
        }
        scanner.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        names=new ArrayList<>(names);names.set(0,"Phone only");
        radio.setAdapter(new ArrayAdapter<>(this, android.R.layout.simple_spinner_dropdown_item, names));
        scanner.setSelection(lx);
        radio.setSelection(kia);
        if (!RelayService.running && devices.isEmpty()) RelayService.message = "Enable Bluetooth and pair the OBDLink LX.";
        else if (!RelayService.running && (RelayService.message.startsWith("Allow Nearby") || RelayService.message.startsWith("Enable Bluetooth")))
            RelayService.message = "Choose the LX to start a drive.";
    }

    private void startRelay(boolean testDct) {
        if(testDct&&(!isForte()||!KiaLink.prefs(this).getBoolean("dct_confirmed_gt",false)))return;
        if(copying||RelayService.running||RelayService.saving())return;
        checkTargets();
        if (!permitted()) { ask(); return; }
        int a = scanner.getSelectedItemPosition() - 1, b = radio.getSelectedItemPosition() - 1;
        if (a < 0 || a >= devices.size()) {
            RelayService.message = "Open Scanner & display and select the LX.";
            return;
        }
        if (a == b || b >= devices.size()) {
            RelayService.message = "Choose Phone only or a separate Kia display.";
            return;
        }
        String lxName = devices.get(a).getName();
        if (!AutoStartPolicy.isLx(lxName)) {
            RelayService.message = "Select OBDLink LX as the scanner.";
            return;
        }
        String kia=b<0?"":devices.get(b).getAddress();
        getPreferences(0).edit().putString("radio",kia).putBoolean("groups",group.isChecked()).putBoolean("gps",gps.isChecked())
                .putString("lx",devices.get(a).getAddress()).apply();
        Intent intent = new Intent(this, RelayService.class);
        intent.putExtra("dct",testDct);
        intent.putExtra("scanner", devices.get(a).getAddress());
        intent.putExtra("radio",kia);
        int tag=tune.getSelectedItemPosition();
        intent.putExtra("tag",tag);getPreferences(0).edit().putInt("tag59",tag).apply();
        intent.putExtra("profile",preset).putExtra("mask",mask).putExtra("motion",motion.isChecked());
        getPreferences(0).edit().putBoolean("motion",motion.isChecked()).apply();
        getSharedPreferences("kia_link",0).edit().putInt("tag59",tag).putString("scanner",devices.get(a).getAddress())
            .putString("radio",kia).putBoolean("group",group.isChecked()).putBoolean("motion",motion.isChecked())
            .putInt("profile",preset).putInt("mask",mask)
            .putBoolean("armed",!kia.isEmpty()&&automatic.isChecked()).apply();
        intent.putExtra("gps",gps.isChecked());intent.putExtra("group",group.isChecked());
        logInfo.setText("Auto log  ·  "+DriveLog.BUDGET_LABEL+" drive budget  ·  No auto-delete");
        try { startForegroundService(intent); }
        catch (RuntimeException failure) { RelayService.message = "Could not start relay. Check Nearby devices permission."; }
    }
}
