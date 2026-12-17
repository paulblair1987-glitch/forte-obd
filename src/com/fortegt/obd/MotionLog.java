package com.fortegt.obd;
import android.hardware.*;
import android.os.*;
import android.content.Context;

/** Hardware inventory and opt-in motion only. No camera, audio, contacts or coordinates. */
final class MotionLog implements SensorEventListener {
    private final SensorManager manager;
    private final ScanLoop.Log sink;
    private final long[] last=new long[32];
    private HandlerThread worker;
    private volatile boolean closed;
    private final boolean radio;
    private final int[] types={1,4,10,9,11,6,2};
    private final int[] hz={100,100,50,25,50,5,10};
    volatile int enabled;
    volatile long samples;
    MotionLog(Context c,ScanLoop.Log sink){this(c,sink,false);}
    MotionLog(Context c,ScanLoop.Log sink,boolean radio){
        manager=(SensorManager)c.getSystemService(Context.SENSOR_SERVICE);
        this.sink=sink;this.radio=radio;
    }
    static String inventory(Context c){
        StringBuilder b=new StringBuilder("Android sensors available to this app\n");
        try{
            SensorManager m=(SensorManager)c.getSystemService(Context.SENSOR_SERVICE);
            if(m!=null)for(Sensor s:m.getSensorList(Sensor.TYPE_ALL))b.append(s.getType()).append("  ").append(s.getName()).append("  ·  ").append(s.getMinDelay()).append(" µs min\n");
            if(b.indexOf("µs")<0)b.append("No Android sensors reported. Kia navigation may use private hardware.");
        }catch(RuntimeException bad){b.append("Inventory unavailable");}
        return b.toString();
    }
    void start(boolean record){
        try{
            if(manager==null){sink.write("inventory","no manager");return;}
            int count=0;
            for(Sensor s:manager.getSensorList(Sensor.TYPE_ALL)){
                sink.write("inventory",s.getType()+";"+s.getName().replaceAll("[^A-Za-z0-9 ._+-]","_")+";"+s.getMinDelay()+";"+s.getResolution()+";"+s.getMaximumRange());count++;
            }
            sink.write("inventory_count",""+count);
            if(!record)return;
            worker=new HandlerThread("Forte motion",android.os.Process.THREAD_PRIORITY_BACKGROUND);worker.start();
            Handler handler=new Handler(worker.getLooper());
            for(int i=0;i<(radio?2:types.length);i++){
                int p=types[i],target=radio?5:hz[i];
                try{
                    Sensor s=manager.getDefaultSensor(p);
                    if(s!=null&&manager.registerListener(this,s,1000000/target,handler)){
                        enabled++;sink.write("motion_on",p+";"+target);
                    }
                }catch(RuntimeException bad){sink.write("motion_error",""+p);}
            }
        }catch(RuntimeException bad){sink.write("inventory","unavailable");}
    }
    public void onSensorChanged(SensorEvent e){
        int p=e.sensor.getType();
        if(closed||p<0||p>=last.length)return;
        int rate=0;
        for(int i=0;i<types.length;i++)if(p==types[i])rate=radio?5:hz[i];
        if(rate==0||e.timestamp-last[p]<900000000L/rate)return;
        last[p]=e.timestamp;
        StringBuilder line=new StringBuilder(96);
        line.append(p).append(';').append(e.timestamp).append(';').append(e.accuracy);
        for(int i=0;i<Math.min(e.values.length,p==6?1:p==11?5:3);i++)line.append(';').append(e.values[i]);
        sink.write("motion",line.toString());samples++;
    }
    public void onAccuracyChanged(Sensor s,int a){}
    void close(){
        closed=true;
        if(worker!=null){
            try{manager.unregisterListener(this);}catch(RuntimeException ignored){}
            worker.quitSafely();
        }
    }
}
