package com.fortegt.obd;
import java.io.*;
import java.util.*;

/** V5 or opt-in V6 with an appended TCM observation. One outstanding request. Always serialize current state, no playback queue. */
final class DriveStream {
    static final UUID ID=UUID.fromString("522daf22-4384-41e7-a4fe-625fed9bd572");
    static final int MAGIC=0x46544705;
    boolean extended;
    private long seenDct=-1;
    final String id;
    final Telemetry data;
    private final long[] seq=new long[256],at=new long[256];
    private long counter;
    DriveStream(String id,Telemetry data){this.id=id;this.data=data;data.driveId=id;}
    synchronized void publish(int p,Double v,long time,Integer gear,String raw){
        if(p==164)data.putGear(v,gear,raw,time);else data.put(p,v,time);
        seq[p]=++counter; at[p]=time;
    }
    synchronized long sequence(){return counter;}
    void header(DataOutputStream out)throws IOException{
        out.writeInt(extended?MAGIC+1:MAGIC);out.writeUTF(id);out.writeUTF(data.bitmap());
        for(int k=0;k<256;k+=8){
            int mask=0;
            for(int b=0;b<8;b++)if(data.supports(k+b))mask|=1<<b;
            out.writeByte(mask);
        }
        out.writeShort(data.ratio);out.writeBoolean(data.showAfr);
    }
    static DriveStream readHeader(DataInputStream in,Telemetry data)throws IOException{
        int magic=in.readInt();if(magic!=MAGIC&&magic!=MAGIC+1)throw new IOException("Update both GT Performance apps to 0.5.12");
        String id=in.readUTF(),bitmap=in.readUTF();
        if(!id.matches("[a-f0-9-]{36}")||bitmap.length()>150||!bitmap.matches("[0-9A-F: ]+"))throw new IOException("Invalid drive header");
        boolean[] support=new boolean[256];
        for(int k=0;k<256;k+=8){int m=in.readUnsignedByte();for(int b=0;b<8;b++)support[k+b]=(m&(1<<b))!=0;}
        int ref=in.readUnsignedShort(),unit=in.readUnsignedByte();
        if(!Profiles.validRatio(ref)||unit>1)throw new IOException("Invalid fuel setting");
        data.ratio=ref;data.showAfr=unit==1;
        data.configure(support,bitmap);data.liveMode();
        DriveStream stream=new DriveStream(id,data);stream.extended=magic==MAGIC+1;return stream;
    }
    synchronized byte[] snapshot(long now,int packet)throws IOException{
        ByteArrayOutputStream buf=new ByteArrayOutputStream(320);DataOutputStream out=new DataOutputStream(buf);
        out.writeInt(packet);out.writeLong(now);
        out.writeByte(data.profile);
        int mask=0;
        for(int i=0;i<Profiles.EXTRA.length;i++)if(seq[Profiles.EXTRA[i]]!=0)mask|=1<<i;
        out.writeInt(mask);
        for(int p:Profiles.ALL){
            if(Profiles.index(p)>=0&&(mask&(1<<Profiles.index(p)))==0)continue;
            out.writeLong(seq[p]);
            out.writeInt((int)Math.max(0,Math.min(60000,now-at[p])));
            Double v=data.get(p,now);
            out.writeDouble(v==null?Double.NaN:v);
        }
        Integer code=data.actualGear(now);
        out.writeByte(code==null?0:code);Tiles.write(out,data.layout);
        if(extended){
            Dct.Sample s=data.transmission(now);
            out.writeUTF(data.dctState);
            out.writeBoolean(s!=null);
            if(s!=null){out.writeLong(s.time);out.write(s.raw);}
        }
        return buf.toByteArray();
    }
    static final class Frame {
        final long[] ids=new long[256];final int[] ages=new int[256];final double[] values=new double[256];
        final int gear,profile,mask; final long phoneNow; final int[] layout;
        Dct.Sample dct;
        String state="";
        Frame(DataInputStream in,int packet)throws IOException{this(in,packet,false);}
        Frame(DataInputStream in,int packet,boolean extended)throws IOException{
            if(in.readInt()!=packet)throw new IOException("Unexpected frame");
            phoneNow=in.readLong();profile=in.readUnsignedByte();mask=in.readInt();
            if(!Profiles.valid(profile)||mask<0||mask>=(1<<Profiles.EXTRA.length))throw new IOException("Invalid profile");
            for(int p:Profiles.ALL){
            if(Profiles.index(p)>=0&&(mask&(1<<Profiles.index(p)))==0)continue;
                ids[p]=in.readLong();ages[p]=in.readInt();values[p]=in.readDouble();
                if(ids[p]<0||ages[p]<0||ages[p]>60000||Double.isInfinite(values[p])||Math.abs(values[p])>(p==35?96000:65535))
                    throw new IOException("Invalid sample");
            }
            gear=in.readUnsignedByte();layout=Tiles.read(in);
            if(extended){
                state=in.readUTF();
                if(state.length()>64||state.contains("\n")||state.contains("\r"))throw new IOException("Bad TCM status");
                if(in.readBoolean()){
                    long sent=in.readLong();
                    byte[] block=new byte[49];in.readFully(block);
                    dct=Dct.decode(block,sent);
                    if(dct==null||sent<0||sent>phoneNow||phoneNow-sent>Dct.TTL)throw new IOException("Bad TCM frame");
                }
            }
        }
    }
    int apply(Frame f,long received,long rtt,ScanLoop.Log log)throws IOException{
        // Reject the entire frame before publishing any of it.
        if(rtt<0||rtt>60000)throw new IOException("Invalid round trip");
        if(extended&&f.dct!=null&&f.dct.time<seenDct)throw new IOException("Old TCM sample");
        for(int p:Profiles.ALL){
            int i=Profiles.index(p);
            if(i>=0&&(f.mask&(1<<i))==0)continue;
            if(f.ids[p]<seq[p])throw new IOException("Old frame");
        }
        synchronized(data){return commit(f,received,rtt,log);}
    }
    private int commit(Frame f,long received,long rtt,ScanLoop.Log log){
        int count=0;data.profile=f.profile;data.layout=f.layout;int mask=f.mask;
        for(int p:Profiles.ALL){
            if(Profiles.index(p)>=0&&(mask&(1<<Profiles.index(p)))==0)continue;
            if(f.ids[p]==seq[p]||!data.supports(p))continue;
            seq[p]=f.ids[p];
            long age=f.ages[p]+rtt;
            long t=received-age; // upper age bound. Never rely on phone and radio clocks matching.
            // A variable round trip can move a conservative timestamp backwards.
            // Consume the sequence but keep the original observation and expiry.
            boolean fresh=!Double.isNaN(f.values[p]) && age<=Profiles.ttl(p);
            if(fresh && t<=at[p] && (p==12||p==11||p==13||Profiles.fuelChannel(p)) && data.get(p,received)!=null){
                if(Profiles.fuelChannel(p))data.reason(p,"Held");
                log.write("timing_hold",seq[p]+";"+p+";"+(at[p]-t)+";"+age);
                continue;
            }
            Double value=!fresh||t<=at[p]?null:f.values[p];
            if(p==164)data.putGear(value,age<=Telemetry.ttl(p)&&f.gear>=1&&f.gear<=7?f.gear:null,"",t);
            else data.put(p,value,t);
            if(value==null&&Profiles.fuelChannel(p)){
                boolean expired=age>Profiles.ttl(p),missing=Double.isNaN(f.values[p]);
                data.reason(p,expired?"Expired":missing?"ECU unavailable":"Relay delay");
                log.write(expired?"fuel_expired":missing?"fuel_unavailable":"fuel_timing",seq[p]+";"+p+";NA;"+age);
            }
            at[p]=Math.max(at[p],t);
            if(value!=null)count++;
            log.write("sample",seq[p]+";"+p+";"+(value==null?"NA":value)+";"+age);
        }
        if(extended){
            data.dctState=f.state;
            if(f.dct==null)data.dct=null;
            else if(f.dct.time>seenDct){
                seenDct=f.dct.time;
                long age=f.phoneNow-seenDct+rtt;
                Dct.Sample local=age<0||age>Dct.TTL?null:Dct.decode(f.dct.raw,received-age);
                data.acceptDct(local);
                if(local!=null)log.write("dct",local.csv());
            }
        }
        return count;
    }
}

