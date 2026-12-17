package com.fortegt.obd;
/** No addresses, positions or scanner commands. Future drivers must convert to these units. */
final class SensorBus {
    enum Channel {
        GPS_MPH(0,300,2500), MANIFOLD_PSI_ABS(0,100,600), BARO_PSI_ABS(5,18,6000),
        LAMBDA(.4,3,700), OIL_PSI(0,250,1000), OIL_F(-60,400,5000);
        final double min,max;final long ttl;
        Channel(double a,double b,long t){min=a;max=b;ttl=t;}
    }
    interface Input { void start(SensorBus target); void stop(); }
    private final ScanLoop.Log log;
    private final long[] times=new long[Channel.values().length];
    private final double[] values=new double[times.length];
    private long first;
    private int fixes;
    SensorBus(ScanLoop.Log sink){log=sink;}
    synchronized boolean accept(Channel c,long at,long now,double value,double accuracy){
        int k=c.ordinal();
        if(at<=times[k]||at>now||now-at>c.ttl||!(value>=c.min&&value<=c.max)||
           !(accuracy==-1||accuracy>=0&&accuracy<1000))return false;
        times[k]=at;values[k]=value;
        if(c==Channel.GPS_MPH&&fixes++==0)first=at;
        log.write("aux",c.name()+";"+at+";"+value+";"+accuracy+";"+(now-at));
        return true;
    }
    synchronized Double read(Channel c,long now){
        int k=c.ordinal();
        return times[k]>0&&now>=times[k]&&now-times[k]<=c.ttl?values[k]:null;
    }
    synchronized double gpsHz(){return fixes<2?0:(fixes-1)*1000.0/(times[0]-first);}
    synchronized Double boost(long now){
        Double m=read(Channel.MANIFOLD_PSI_ABS,now),b=read(Channel.BARO_PSI_ABS,now);
        return m==null||b==null?null:m-b;
    }
}

