package com.fortegt.obd;

import java.io.IOException;
import java.util.Arrays;
import java.util.Locale;

final class Obd {
    static final double PSI_PER_KPA = 0.1450377377, MPH_PER_KPH = 0.6213711922;
    static final int[] PIDS = {0x0C,0x0D,0x0B,0x33,0x05,0x0F,0x11,0x0E,0x62,0x63,0xA4};
    static final String[] NAMES = {"RPM","Speed mph","MAP psi abs","BARO psi abs","Coolant F","Intake F","Throttle %","Timing deg","Actual torque %","Reference torque Nm","A4 gear ratio"};
    interface Adapter { String exchange(String command, int timeoutMs) throws IOException; }
    interface Trace { void reply(String command, String reply); }
    static String[] setupCommands() {
        return new String[]{"ATE0","ATL0","ATS0","ATH0","ATSP0"};
    }
    private final Adapter adapter;
    private final Trace trace;
    private Integer gearStatus;
    private String gearRaw = "";
    Integer gearStatus(){return gearStatus;}
    String gearRaw(){return gearRaw;}
    static Integer decodeGearStatus(byte[] d){return d!=null&&(d[0]&1)!=0 ? (d[1]&0xF0)>>>4 : null;}
    private final byte[][] maps = new byte[8][];
    Obd(Adapter adapter) throws IOException { this(adapter, (c,r)->{}, s->{}); }
    static final String NO_ECU="No OBD-II response. Turn ignition on and retry";
    interface Stage { void status(String s); }
    Obd(Adapter adapter, Trace trace, Stage stage) throws IOException {
        this.adapter=adapter; this.trace=trace;
        stage.status("ADAPTER SETUP | ELM327");
        for(String cmd:setupCommands()) {
            String reply=exchange(cmd,2500);
            if(!reply.toUpperCase(Locale.US).contains("OK")) throw new IOException("Adapter rejected "+cmd);
        }
        stage.status("WAITING FOR ECU | ignition on");
        maps[0]=queryMap(0,12000);
        if(maps[0]==null) throw new IOException(NO_ECU);
        stage.status("PID SCAN | Mode 01");
        for(int i=1;i<maps.length && advertised(maps[i-1],32);i++) {
            maps[i]=queryMap(i*32,3000);
            if(maps[i]==null) break;
        }
    }
    String exchange(String command,int timeout) throws IOException {
        if (!allowed(command)) throw new IOException("Blocked command");
        String response=adapter.exchange(command,timeout); trace.reply(command,response); return response;
    }
    static boolean allowed(String command) {
        if (Arrays.asList(setupCommands()).contains(command)) return true;
        if (!command.matches("01[0-9A-F]{2}")) return false;
        int pid = Integer.parseInt(command.substring(2), 16);
        if (pid % 32 == 0) return true;
        for (int supported : PIDS) if (pid == supported) return true;
        return false;
    }
    boolean supports(int pid) { return pid>0 && pid<=255 && advertised(maps[(pid-1)/32],(pid-1)%32+1); }
    boolean[] supported() { boolean[] b=new boolean[256]; for(int i=1;i<256;i++) b[i]=supports(i); return b; }
    String bitmapReport() { StringBuilder s=new StringBuilder(); for(int i=0;i<maps.length;i++) if(maps[i]!=null) { s.append(String.format(Locale.US,"%02X: ",i*32)); for(byte b:maps[i]) s.append(String.format(Locale.US,"%02X",b&255)); s.append("  "); } return s.toString(); }
    private byte[] queryMap(int pid,int timeout) throws IOException { return parse(exchange(String.format(Locale.US,"01%02X",pid),timeout),pid,4,true); }
    Double read(int pid) throws IOException {
        if(!supports(pid)) return null;
        int length=pid==0x0C||pid==0x63?2:pid==0xA4?4:1;
        byte[] d=payload(exchange(String.format(Locale.US,"01%02X",pid),2200),pid,length);
        if(pid==0xA4){
            gearStatus=decodeGearStatus(d);
            gearRaw=d==null?"":String.format(Locale.US,"%02X%02X%02X%02X",d[0]&255,d[1]&255,d[2]&255,d[3]&255);
        }
        return decode(pid,d);
    }
    static Double decode(int pid,byte[] d) {
        if(d==null)return null; int a=d[0]&255;
        switch(pid) {
            case 0x0C:return ((a<<8)|(d[1]&255))/4.0;
            case 0x0D:return a*MPH_PER_KPH;
            case 0x0B:case 0x33:return a*PSI_PER_KPA;
            case 0x05:case 0x0F:return (a-40)*1.8+32;
            case 0x11:return a*100.0/255;
            case 0x0E:return a/2.0-64;
            case 0x62:return a-125.0;
            case 0x63:return (double)((a<<8)|(d[1]&255));
            // A1 validity bit; C/D represent ratio. A0/B high nibble is decoded separately.
            case 0xA4:return (a&2)!=0 ? (((d[2]&255)<<8)|(d[3]&255))/1000.0 : null;
            default:throw new IllegalArgumentException("Unknown PID");
        }
    }
    static boolean advertised(byte[] bitmap,int p) {return bitmap!=null && p>=1&&p<=32&&bitmap.length==4&&(bitmap[(p-1)/8]&(128>>((p-1)%8)))!=0;}
    // Only PID 01 has a separately meaningful common status byte. Never OR
    // readiness flags across controllers or select a responder by line order.
    static final class Monitor {
        final Double status;
        final String readiness;
        Monitor(Double s,String r){status=s;readiness=r;}
    }
    static Monitor monitor(String reply){
        String first=null;
        boolean multiple=false;
        for(String line:reply.toUpperCase(Locale.US).split("[\\r\\n]+")){
            String h=line.replace("SEARCHING...","").replace(">","").replaceAll("\\s+","");
            if(h.isEmpty()||h.equals("0101"))continue;
            if(!h.matches("4101[0-9A-F]{8}"))return new Monitor(null,"INVALID");
            String payload=h.substring(4);
            if(first==null)first=payload;
            else if(!first.regionMatches(0,payload,0,2))return new Monitor(null,"CONFLICT");
            else if(!first.equals(payload))multiple=true;
        }
        if(first==null)return new Monitor(null,"INVALID");
        return new Monitor((double)Integer.parseInt(first.substring(0,2),16),multiple?"MULTI":first);
    }
    static byte[] payload(String r,int pid,int len){return parse(r,pid,len,false);}
    // Union support bitmaps; reject conflicting multi-ECU values rather than choose an arbitrary reply.
    static byte[] parse(String r,int pid,int len,boolean union) {
        String prefix=String.format(Locale.US,"41%02X",pid); byte[] result=null;
        for(String line:r.toUpperCase(Locale.US).split("[\\r\\n]+")) {
            String h=line.replace("SEARCHING...", "").replace(">", "").replaceAll("\\s+", "");
            if(h.contains("STOPPED")||h.contains("ERROR")||h.contains("NODATA")||
               h.contains("UNABLETOCONNECT")||h.contains("BUFFERFULL")||h.equals("?"))return null;
            if(!h.startsWith(prefix))continue;
            if(h.length()!=4+2*len||!h.matches("[0-9A-F]+"))return null;
            byte[] bytes=new byte[len]; for(int i=0;i<len;i++)bytes[i]=(byte)Integer.parseInt(h.substring(4+2*i,6+2*i),16);
            if(result==null)result=bytes; else if(union) {for(int i=0;i<len;i++)result[i]|=bytes[i];} else if(!Arrays.equals(result,bytes))return null;
        } return result;
    }
}
