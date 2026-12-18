package com.fortegt.obd;

import android.os.IBinder;
import android.os.SystemClock;
import java.lang.reflect.Method;
import java.util.Locale;
import java.util.concurrent.*;

/** Optional Gen5W observations. Never publish as OBD, never infer a gear. */
final class FactoryProbe {
    private static final String[] LABEL={"Speed km/h","Steering °","Brake raw","Pedal raw","Selector raw","Park raw","Charge %"};
    private static final String[] METHOD={"getCarSpeed","navi_getSasAngleVal","getCylPrsrVal","getAccelPdlVal","getGearPosition","getGearPStatus","getBatSoc"};
    private static final class Frame {
        final long at=SystemClock.elapsedRealtime();
        final Double[] v=new Double[METHOD.length];
    }
    private final ScheduledExecutorService worker=Executors.newSingleThreadScheduledExecutor();
    private ScheduledFuture<?> task;
    private volatile Frame frame;
    private volatile CsvLog sink;
    private volatile int generation;
    private Object hscan,micom;
    private long retry;
    private final Method[] reads=new Method[METHOD.length];
    private static Object service(String name,String type)throws Exception {
        Object binder=Class.forName("android.os.ServiceManager").getMethod("checkService",String.class).invoke(null,name);
        if(!(binder instanceof IBinder)||!type.equals(((IBinder)binder).getInterfaceDescriptor()))return null;
        return Class.forName(type+"$Stub").getMethod("asInterface",IBinder.class).invoke(null,binder);
    }
    private void bind(){
        retry=SystemClock.elapsedRealtime()+15000;
        java.util.Arrays.fill(reads,null);
        hscan=micom=null;
        try{hscan=service("tm_hscan_service","com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService");}
        catch(Exception|LinkageError ignored){}
        try{micom=service("com.hkmc.micom.system","com.hkmc.micom.ISystemService");}
        catch(Exception|LinkageError ignored){}
        for(int i=0;i<reads.length;i++)try{
            Class<?> api=Class.forName(i==5?"com.hkmc.micom.ISystemService":"com.hkmc.telematics.hscan.tm_interface.ITM_HSCANService");
            reads[i]=i==0?api.getMethod(METHOD[i],byte.class):api.getMethod(METHOD[i]);
        }catch(Exception|LinkageError ignored){}
    }
    private void poll(int token){
        if(token!=generation)return;
        if(SystemClock.elapsedRealtime()>=retry)bind();
        Frame f=new Frame();
        CsvLog log=sink;
        for(int i=0;i<reads.length;i++){
            if(token!=generation)return;
            Object src=i==5?micom:hscan;
            if(src==null||reads[i]==null)continue;
            if(i==5&&(f.v[0]==null||f.v[0]!=0||f.v[4]==null||f.v[4]!=0))continue;
            try{
                Object o=i==0?reads[i].invoke(src,(byte)0):reads[i].invoke(src);
                double v=o instanceof Number?((Number)o).doubleValue():i==5&&o instanceof Boolean?((Boolean)o?1:0):Double.NaN;
                f.v[i]=FactoryValues.decode(i,v);
            }catch(Exception|LinkageError unavailable){reads[i]=null;}
        }
        if(token!=generation||SystemClock.elapsedRealtime()-f.at>1000)return;
        frame=f;
        if(log==null||log!=sink)return;
        StringBuilder s=new StringBuilder();
        for(int i=0;i<f.v.length;i++)s.append(i==0?"":";").append(f.v[i]==null?"NA":f.v[i].toString());
        log.row(f.at,"factory","speed_kmh;steer_deg;brake_raw;pedal_raw;selector_raw;park_raw;charge_pct",s.toString(),"Gen5W experimental","poll start, not ECU timestamp");
    }
    void set(boolean enable,CsvLog log){
        sink=enable?log:null;
        if(enable&&task==null){
            final int token=++generation;
            task=worker.scheduleWithFixedDelay(()->poll(token),0,250,TimeUnit.MILLISECONDS);
        }else if(!enable&&task!=null){generation++;task.cancel(false);task=null;frame=null;}
    }
    void close(){set(false,null);worker.shutdownNow();}
    Double[] dashboardValues(long now){
        Frame sample=frame;
        if(task==null||sample==null||now<sample.at||now-sample.at>1000)return null;
        return sample.v;
    }
    String describe(long now){
        if(task==null)return "Factory discovery is off.";
        Frame f=frame;
        if(f==null||now-f.at>1000||now<f.at)return "Factory feed waiting or expired";
        StringBuilder b=new StringBuilder("Gen5W · poll age "+(now-f.at)+" ms\nRaw inputs are uncalibrated. Selector 0 is unknown.\n");
        for(int i=0;i<LABEL.length;i++)b.append('\n').append(LABEL[i]).append("    ").append(f.v[i]==null?"—":String.format(Locale.US,"%.1f",f.v[i]));
        return b.toString();
    }
}
