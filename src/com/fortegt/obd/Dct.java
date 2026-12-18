package com.fortegt.obd;

import java.io.*;
import java.util.Locale;

/** One observed 2023 Forte GT 7-DCT data block. No command is accepted from the radio. */
final class Dct {
    static final int TTL=1500;
    static final String READY="TCM ready · waiting for engaged gear";
    static final String READ="2201A4";
    // LX per-request header. One literal only, same data identifier and response checks.
    static final String SHORT="STPX H:7E1,D:2201A4,R:1";
    static boolean permits(String cmd) {
        switch(cmd) {
            case "ATDPN": case "ATCAF1": case "ATCFC1": case "ATH1":
            case SHORT: case "ATSH7E1": case READ: case "ATSH7DF": case "ATH0": return true;
            default: return false;
        }
    }

    // Only complete, prompt-terminated replies allow subsequent exchanges.
    // A stop between commands may still restore defaults on a synchronized link.
    static final class Link {
        volatile boolean changing,uncertain;
        private boolean restoreFailed;
        boolean restore(String cmd){return changing&&("ATSH7DF".equals(cmd)||"ATH0".equals(cmd));}
        void begin(String cmd,boolean stopping)throws IOException{
            if(uncertain||stopping&&!restore(cmd))throw new IOException("LX closed");
            if("ATH1".equals(cmd)){changing=true;restoreFailed=false;}
        }
        void complete(String cmd,String response){
            if(!restore(cmd))return;
            if(!"OK".equals(response.trim()))restoreFailed=true;
            if("ATH0".equals(cmd)){
                uncertain=restoreFailed;changing=restoreFailed;
            }
        }
        void lost(){if(changing)uncertain=true;}
        boolean incomplete(){return uncertain||changing;}
    }

    static String gear(int v) {
        if(v==0)return "P/N";
        if(v==14)return "R";
        return v>=1&&v<=7?String.valueOf(v):null;
    }
    private static int word(byte[] p,int i){return ((p[i]&255)<<8)|(p[i+1]&255);}
    static final class Sample {
        final int current,next;
        final double odd,even,rpm;
        final long time;
        final byte[] raw;
        Sample(byte[] bytes,long at) {
            raw=bytes.clone();
            time=at;
            current=raw[26]&255;
            next=raw[27]&255;
            odd=(short)word(raw,18)/4.0;
            even=(short)word(raw,20)/4.0;
            rpm=word(raw,7)/4.0;
        }
        // XTOOL temperature words follow the three-byte service prefix at 32 and 34.
        Double temp(int shaft){
            int c=(short)word(raw,shaft==1?32:34);
            // Only publish the nonnegative single-byte layout seen on this TCU.
            return c>0&&c<255?c*1.8+32:null;
        }
        String degrees(int shaft){
            Double f=temp(shaft);
            return f==null?"—":String.format(Locale.US,"%.1f",f);
        }
        String csv(){return time+";"+gear(current)+";"+gear(next)+";"+rpm+";"+odd+";"+even+";"+degrees(1)+";"+degrees(2);}
        boolean stationaryFirst(){
            // In the captured idle blocks both signed slip values equal engine RPM,
            // which corresponds to zero input-shaft speed on both shafts.
            return raw[9]==0&&current==1&&next==1&&rpm>=400&&rpm<=1550&&odd==rpm&&even==rpm;
        }
    }
    static Sample decode(byte[] p,long time) {
        if(p==null||p.length!=49||gear(p[26]&255)==null||gear(p[27]&255)==null)return null;
        int[] prefix={0x62,1,0xA4,255,255,255,128};
        for(int i=0;i<prefix.length;i++)if((p[i]&255)!=prefix[i])return null;
        Sample s=new Sample(p,time);
        return s.rpm<=8500?s:null;
    }

    // ATH1, ATS0, automatic formatting. Require the exact responding module and PCI sequence.
    static Sample parse(String reply,long time) {
        if(reply==null||reply.length()>512)return null;
        byte[] bytes=new byte[49];
        int line=0,used=0;
        for(String row:reply.toUpperCase(Locale.US).split("[\\r\\n]+")){
            String h=row.replace(" ","").trim();
            if(h.isEmpty())continue;
            if(line>=8||!h.matches("7E9[0-9A-F]{16}"))return null;
            if(line==0?!h.startsWith("1031",3):Integer.parseInt(h.substring(3,5),16)!=32+line)return null;
            for(int i=line==0?7:5;i<h.length()&&used<49;i+=2)
                bytes[used++]=(byte)Integer.parseInt(h.substring(i,i+2),16);
            line++;
        }
        return line==8&&used==49?decode(bytes,time):null;
    }

    final Obd.Adapter wire;
    final ScanLoop.Clock clock;
    final ScanLoop.Log log;
    final Telemetry data;
    int passes,slowStreak;
    boolean tryShort,shortRead;
    private boolean shortChecked;
    private long queryMs,lastEnd;
    private boolean noData,retryFrame;
    private long warmSince=-1;
    private int missing,startupMisses;
    private long staleSince=-1;
    private final boolean automatic;
    private long ignitionWaitSince=-1;
    private long gearEvidenceAt=-1;
    private int neutralCount,stoppedFirstCount;
    private boolean entryConfirmed;
    private void resetGearEvidence(){
        gearEvidenceAt=-1;neutralCount=0;stoppedFirstCount=0;entryConfirmed=false;
    }
    private void gap(){prior=null;peakCount=0;resetGearEvidence();}
    private Sample prior;
    private int penalty;
    private long lastPeak=-1;
    private int peakCount;
    boolean disabled;
    private int parkRetries;
    long due;
    Dct(Obd.Adapter wire,ScanLoop.Clock clock,ScanLoop.Log log,Telemetry data) {
        this(wire,clock,log,data,false);
    }
    Dct(Obd.Adapter wire,ScanLoop.Clock clock,ScanLoop.Log log,Telemetry data,boolean automatic) {
        this.wire=wire;this.clock=clock;this.log=log;this.data=data;this.automatic=automatic;
        state("Parked check 0/3");
    }
    private void state(String text){
        if(!text.equals(data.dctState)){
            data.dctState=text;log.write("dct_state",text);
        }
    }
    private void disable(String reason){
        disabled=true;
        data.dct=null;
        state("Engine only · "+reason);
    }
    private boolean ok(String cmd)throws IOException{return "OK".equals(wire.exchange(cmd,1200).trim());}
    static boolean truncated(String h){
        String[] lines=h.split("[\\r\\n]+");
        if(lines.length<1||lines.length>7||!lines[0].equals("7E910316201A4FFFFFF"))return false;
        for(int i=1;i<lines.length;i++)if(!lines[i].matches("7E92"+i+"[0-9A-F]{14}"))return false;
        return true;
    }
    private Sample read(boolean compact)throws IOException {
        queryMs=-1;noData=false;retryFrame=false;
        try {
            if(!ok("ATH1"))return null;
            if(!compact&&!ok("ATSH7E1"))return null;
            long at=clock.now();
            String answer=wire.exchange(compact?SHORT:READ,1400);
            queryMs=clock.now()-at;
            noData="NO DATA".equalsIgnoreCase(answer.trim());
            Sample decoded=parse(answer,at);
            // A truncated response from the expected module on a complete prompt
            // may retry after restore. Reject wrong IDs, negatives and bad values.
            if(decoded==null&&answer.length()<512){
                String h=answer.toUpperCase(Locale.US).replace(" ","").trim();
                retryFrame=truncated(h);
            }
            return decoded;
        } finally {
            // Never continue engine polling on an uncertain header.
            boolean normal=compact||ok("ATSH7DF");
            if(!ok("ATH0")||!normal)throw new IOException("DCT restore failed. End drive and reset LX.");
        }
    }
    private boolean allowStationaryFirst(Sample s,long now){
        Double speed=data.get(13,now),rpm=data.get(12,now);
        if(gearEvidenceAt<0||s.time<=gearEvidenceAt||s.time-gearEvidenceAt>TTL)resetGearEvidence();
        if(speed==null||data.age(13,now)>800||rpm==null||data.age(12,now)>800){
            resetGearEvidence();
            return !s.stationaryFirst();
        }
        gearEvidenceAt=s.time;
        if(s.stationaryFirst()&&speed==0){
            // The raw 1/1 pattern also occurs at startup without a known selector state.
            // Require a continuous transition from observed P/N or from live first.
            if(Math.abs(s.rpm-rpm)>150){resetGearEvidence();return false;}
            if(stoppedFirstCount<2)stoppedFirstCount++;
            neutralCount=0;
            return entryConfirmed&&stoppedFirstCount>=2;
        }
        stoppedFirstCount=0;
        if(s.current==0&&s.next==0&&s.raw[9]==0&&speed==0&&s.rpm>=400&&s.rpm<=1550&&Math.abs(s.rpm-rpm)<=150){
            if(neutralCount<2)neutralCount++;
            entryConfirmed=neutralCount>=2;
        }else{
            neutralCount=0;
            entryConfirmed=s.current==1;
        }
        return true;
    }
    private void record(Sample s){
        long now=clock.now();
        if(!allowStationaryFirst(s,now)){
            data.dct=null;
            prior=null;peakCount=0;
            state(READY);
            log.write("dct_stationary_first",s.csv());
            return;
        }
        data.acceptDct(s);
        state("TCM live");
        log.write("dct",s.csv());
        boolean continuous=prior!=null&&s.time>prior.time&&s.time-prior.time<=900;
        if(!continuous||s.current!=prior.current||s.next!=prior.next){
            String type=!continuous?"baseline":s.current!=prior.current?"current":"next";
            log.write("dct_shift",type+";"+(continuous?gear(prior.current):"")+";"+
                    (continuous?gear(prior.next):"")+";"+(continuous?s.time-prior.time:0)+";"+s.csv());
            peakCount=0;
        }
        // Observation marker only. Never treat a free shaft difference as wear.
        double diff=(s.current%2==1)?s.odd:s.even;
        if(s.current>=2&&s.current<=7&&s.next==s.current&&Math.abs(diff)>=100){
            if(++peakCount==2&&(lastPeak<0||s.time-lastPeak>=2000)){
                log.write("dct_delta",s.csv());lastPeak=s.time;
            }
        }else peakCount=0;
        prior=s;
    }
    void poll()throws IOException {
        long now=clock.now();
        if(disabled||now<due)return;
        if(passes==3&&now-lastEnd<115)return;
        Double speed=data.get(13,now),rpm=data.get(12,now);
        if(speed==null||rpm==null||data.age(13,now)>800||data.age(12,now)>800){
            if(staleSince<0){
                staleSince=now;gap();
                if(passes<3)passes=0;
                state("Waiting for engine data");
            }
            if(now-staleSince>=6000)disable("slow engine data");
            return;
        }
        staleSince=-1;
        if(passes<3&&speed==0&&rpm>1450){
            if(warmSince<0)warmSince=now;
            if(now-warmSince>=120000){disable("high idle · restart when warm");return;}
            if(passes!=0)passes=0;
            state("Waiting for warm idle · stay in Park");due=now+800;return;
        }
        if(automatic&&passes==0&&speed==0&&rpm<450){
            if(ignitionWaitSince<0)ignitionWaitSince=now;
            if(now-ignitionWaitSince>=30000){disable("engine did not reach idle");return;}
            state("Waiting for idle · stay in Park");due=now+500;return;
        }
        if(passes<3&&(speed!=0||rpm<450)){
            disable("park at idle before starting");return;
        }
        if(passes==0){
            String protocol=wire.exchange("ATDPN",1000).trim();
            if(!"6".equals(protocol)&&!"A6".equals(protocol)){disable("CAN protocol mismatch");return;}
            if(!ok("ATCAF1")||!ok("ATCFC1")){disable("LX setup rejected");return;}
        }
        long before=clock.now();
        boolean trial=tryShort&&!shortChecked&&passes==1;
        boolean compact=shortRead||trial;
        Sample s=read(compact);
        long end=clock.now(),cost=end-before;
        log.write("dct_ms",String.valueOf(cost));
        lastEnd=end;
        log.write("dct_time",before+";"+queryMs+";"+cost+";"+(compact?"LX":"classic")+";"+(s!=null?1:0));
        if(cost>=350)log.write("slow_tcm",queryMs+";"+cost+";"+(compact?"LX":"classic"));
        if(trial){
            shortChecked=true;
            shortRead=s!=null&&cost<=550;
            log.write("dct_transport",shortRead?"LX validated format":"classic fallback");
            if(!shortRead){
                log.write("dct_short_fallback",retryFrame?"incomplete":noData?"no_data":s==null?"invalid":"late");
                // Discard the experimental reply in full. Re-establish both defaults.
                if(!ok("ATSH7DF")||!ok("ATH0"))throw new IOException("DCT restore failed. Reset LX.");
                passes=0;due=end+450;state("Parked check 0/3");return;
            }
        }
        if(shortRead&&s==null&&(noData||retryFrame)){
            // One-way downgrade for this drive. Never parse or publish a partial block.
            shortRead=false;
            log.write("dct_short_fallback",retryFrame?"incomplete_live":"no_data_live");
            if(!ok("ATSH7DF")||!ok("ATH0"))throw new IOException("DCT restore failed. Reset LX.");
        }
        if(s==null){
            gap();
            if((noData||retryFrame)&&++missing<=2){
                if(passes<3){if(++startupMisses>2){disable("repeated incomplete parked checks");return;}passes=0;prior=null;}
                log.write("dct_retry",missing+";"+(noData?"no_data":"incomplete"));
                // Keep the last good observation only until its original expiry.
                state(noData?"No TCM data · retrying":"Incomplete TCM frame · retrying");
                due=end+(missing==1?600:1200);return;
            }
            disable("invalid TCM response");return;
        }
        if(missing>0){log.write("dct_recovery","reply_after;"+missing);missing=0;}
        log.write("dct_raw",s.time+";"+word(s.raw,32)+";"+word(s.raw,34));
        if(cost>550){
            gap();
            // Keep the engine scheduling penalty. A delayed header setup can
            // precede a timely reply. Never renew the original sample time.
            ++slowStreak;
            if(passes==3 && slowStreak<3 && queryMs<=400 && end-s.time<=550 && cost<=900){
                record(s);
                resetGearEvidence();
                log.write("dct_accepted_late",s.time+";"+queryMs+";"+cost);
            }else{
                log.write("dct_discard",s.csv()+";"+queryMs+";"+cost+";"+word(s.raw,32)+";"+word(s.raw,34));
            }
            if(slowStreak>=3){disable("3 slow cycles");return;}
            if(passes<3)passes=0;
            penalty=180;due=end+(slowStreak==1&&passes==3?450:900*slowStreak);
            state("Cooling down · retry "+slowStreak+"/2");
            return;
        }
        slowStreak=0;
        if(passes<3){
            boolean matchingIdle=s.raw[9]==0&&s.rpm>=400&&s.rpm<=1550&&Math.abs(s.rpm-rpm)<=150;
            boolean stationarity=s.stationaryFirst();
            if(!matchingIdle||(!stationarity&&(s.current!=0||s.next!=0))){
                log.write("dct_validation",s.current+";"+s.next+";"+(s.raw[9]&255)+";"+s.rpm+";"+rpm);
                // Only a stationary, plausible idle response may wait for Park.
                // Reject the block and restart all three checks, never infer the selector.
                passes=0;gap();
                if(matchingIdle&&parkRetries<2){
                    ++parkRetries;due=end+1500;
                    state("Check Park · retry "+parkRetries+"/2");return;
                }
                disable("P/N or idle mismatch");return;
            }
            passes++;
            if(stationarity)log.write("dct_start_stationary_first",passes+";"+s.csv());
            if(passes<3)state("Parked check "+passes+"/3");
        }
        if(cost>230)penalty=Math.min(250,penalty+90);
        else penalty=Math.max(0,penalty-25);
        int interval=Profiles.fueling(data.profile)?400:245;
        due=passes<3?end+320:Math.max(before+interval+penalty,end+Math.max(115,cost));
        if(passes==3)record(s);
        else log.write("dct_check",s.csv());
    }
}
