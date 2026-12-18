package com.fortegt.obd;
import android.app.*;
import android.bluetooth.*;
import android.content.*;
import android.os.SystemClock;

/** Listen only for an opted-in bonded pair. No scan or background GPS. */
public final class KiaLink extends BroadcastReceiver {
    static SharedPreferences prefs(Context c){return c.getSharedPreferences("kia_link",0);}
    static void note(Context c,String reason){
        String msg=android.text.format.DateFormat.format("HH:mm:ss",System.currentTimeMillis())+"  "+reason;
        prefs(c).edit().putString("event",msg).apply();
        if(RelayService.running&&RelayService.drive!=null)RelayService.drive.write("kia_link",msg);
    }
    static void blocked(Context c,String reason){
        note(c,reason);
        RelayService.message="Auto-start unavailable. Tap Start drive.";
        try{
            NotificationManager n=c.getSystemService(NotificationManager.class);
            if(!n.areNotificationsEnabled())return;
            n.createNotificationChannel(new NotificationChannel("start","Drive reminders",NotificationManager.IMPORTANCE_DEFAULT));
            PendingIntent open=PendingIntent.getActivity(c,42,new Intent(c,RelayActivity.class),PendingIntent.FLAG_IMMUTABLE);
            n.notify(49,new Notification.Builder(c,"start").setSmallIcon(android.R.drawable.stat_sys_data_bluetooth)
                .setContentTitle("Kia connected").setContentText("Open GT Performance and tap Start drive when parked.")
                .setAutoCancel(true).setTimeoutAfter(120000).setContentIntent(open).build());
        }catch(RuntimeException ignored){ /* The status is also available in the app. */ }
    }
    public void onReceive(Context c,Intent event){
        SharedPreferences p=prefs(c);
        if(!p.getBoolean("armed",false))return;
        String action=event.getAction();
        boolean down=BluetoothDevice.ACTION_ACL_DISCONNECTED.equals(action);
        String source;
        if(BluetoothDevice.ACTION_ACL_CONNECTED.equals(action)||down)source="Bluetooth";
        else if(BluetoothHeadset.ACTION_CONNECTION_STATE_CHANGED.equals(action))source="Hands-free";
        else if(BluetoothA2dp.ACTION_CONNECTION_STATE_CHANGED.equals(action))source="Audio";
        else return;
        if(!source.equals("Bluetooth")&&event.getIntExtra(BluetoothProfile.EXTRA_STATE,-1)!=BluetoothProfile.STATE_CONNECTED)return;
        String radio=p.getString("radio",""),scanner=p.getString("scanner","");
        try{
            BluetoothDevice d=android.os.Build.VERSION.SDK_INT>=33
                ?event.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE,BluetoothDevice.class)
                :event.getParcelableExtra(BluetoothDevice.EXTRA_DEVICE);
            if(d==null||!radio.equals(d.getAddress()))return;
            if(down){
                p.edit().remove("last").apply();
                c.getSystemService(NotificationManager.class).cancel(49);
                note(c,"Kia disconnected");
                return;
            }
            long now=SystemClock.elapsedRealtime();
            if(RelayService.running||RelayService.saving()){note(c,source+" linked during an existing drive or save");return;}
            if(!AutoStartPolicy.eligible(true,false,
                d.getBondState()==BluetoothDevice.BOND_BONDED,radio,d.getAddress(),scanner,now,p.getLong("last",-1))){
                note(c,d.getBondState()!=BluetoothDevice.BOND_BONDED?"Pair the Kia first":
                    scanner.isEmpty()||scanner.equals(radio)?"Select a separate scanner":"Recent start attempt. Use Start drive if needed.");
                return;
            }
            BluetoothAdapter adapter=c.getSystemService(BluetoothManager.class).getAdapter();
            if(adapter==null||!adapter.isEnabled()||!BluetoothAdapter.checkBluetoothAddress(scanner)){
                note(c,"Check the saved LX pairing");return;
            }
            BluetoothDevice lx=adapter.getRemoteDevice(scanner);
            if(lx.getBondState()!=BluetoothDevice.BOND_BONDED){
                note(c,"Check the saved LX pairing");return;
            }
            Intent start=new Intent(c,RelayService.class).putExtra("radio",radio)
                .putExtra("scanner",scanner).putExtra("auto",true).putExtra("source",source)
                .putExtra("dct",AutoStartPolicy.isLx(lx.getName()))
                .putExtra("tag",p.getInt("tag59",0)).putExtra("profile",p.getInt("profile",0)).putExtra("mask",p.getInt("mask",15))
                .putExtra("group",p.getBoolean("group",true)).putExtra("motion",p.getBoolean("motion",false));
            if(c.startForegroundService(start)==null){blocked(c,"Could not open service");return;}
            p.edit().putLong("last",now).apply();
            note(c,source+" connected. Starting drive");
        }catch(RuntimeException e){blocked(c,source+" start blocked ("+e.getClass().getSimpleName()+")");}
    }
}
