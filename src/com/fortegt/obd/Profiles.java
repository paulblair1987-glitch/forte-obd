package com.fortegt.obd;
import java.util.*;
/** Only the phone chooses requests. The radio can select a bounded preset. */
final class Profiles {
    static final int PERF=0, DAILY=1, TUNE=2, CHECK=3, MIN=4, CUSTOM=5, LAB=6, FUEL=7;
    static final String[] TAGS={"Unspecified","Stock","Piggyback","ECU tune","TCU tune","ECU + TCU tune","Custom"};
    static final String[] LABEL={"Performance","Street","Tuner","Diagnostics","Essential","Custom","Research","Fueling"};
    static boolean fuelChannel(int pid){return pid==52||pid==68||pid==35;}
    static boolean excursion(Double v){return v!=null&&(v>1.20||v<0.70);}
    static boolean fueling(int mode){return mode==TUNE||mode==FUEL;}
    static final String[] FUELS={"Gasoline  ·  14.70","E10  ·  14.10","E15  ·  13.80","Custom ratio"};
    static final int[] RATIOS={1470,1410,1380};
    // Hundredths. Zero selects unitless lambda for display only.
    static boolean validRatio(int ratio){return ratio>=500&&ratio<=2500;}
    static String mix(Double lambda,int ratio){
        if(lambda==null)return "—";
        return String.format(Locale.US,ratio==0?"%.3f":"%.2f",ratio==0?lambda:lambda*ratio/100.);
    }
    static String range(Telemetry t,int p){
        synchronized(t){
            Double max=t.peak(p);
            return max==null?"—":Profiles.value(p,t.minimum(p))+" – "+Profiles.value(p,max);
        }
    }
    static String labelledRange(Telemetry t,int p){
        synchronized(t){
            return "MIN "+value(p,t.minimum(p))+"   MAX "+value(p,t.peak(p));
        }
    }
    static String note(String s){
        s=s.replaceAll("[^a-zA-Z0-9 ._+/#()-]"," ").trim();
        return s.substring(0,Math.min(60,s.length()));
    }
    static final int[] EXTRA={6,7,52,69,68,35,4,66,70,73,47,60,1,67,76,74,46,31};
    static final String[] NAMES={"STFT %","LTFT %","Lambda B1S1","Relative TPS %","Target lambda","Rail psi","Load %","Module V","Ambient °F","Pedal D %","Fuel %","Catalyst °F","MIL / count","Abs load %","Command %","Pedal E %","Purge %","Run time s"};
    static final int[] ALL=new int[Obd.PIDS.length+EXTRA.length];
    static {System.arraycopy(Obd.PIDS,0,ALL,0,Obd.PIDS.length);System.arraycopy(EXTRA,0,ALL,Obd.PIDS.length,EXTRA.length);}
    static boolean valid(int i){return i>=0&&i<LABEL.length;}
    static int index(int pid){for(int i=0;i<EXTRA.length;i++)if(EXTRA[i]==pid)return i;return -1;}
    static String name(int pid){for(int i=0;i<ALL.length;i++)if(ALL[i]==pid)return i<Obd.PIDS.length?Obd.NAMES[i]:NAMES[i-Obd.PIDS.length];return "Unknown";}
    static int length(int p){
        switch(p){case 1:case 52:return 4;case 31:case 35:case 60:case 66:case 67:case 68:return 2;default:return 1;}
    }
    static Double decode(int p,byte[] d){
        if(d==null||index(p)<0||d.length!=length(p))return null;
        int a=d[0]&255,w=d.length>1?(a<<8)|(d[1]&255):0;
        switch(p){
            case 1:return (double)a;
            case 6:case 7:return (a-128)*100.0/128;
            case 52:case 68:return w==0||w==65535?null:w/32768.0;
            case 31:return (double)w;
            // Endpoint words have no validated pressure on this car. Preserve raw replies.
            case 35:return w==0||w==65535?null:w*10*Obd.PSI_PER_KPA;
            case 60:return (w/10.0-40)*1.8+32;
            case 66:return w/1000.0;
            case 67:return w*100.0/255;
            case 70:return (a-40)*1.8+32;
            default:return a*100.0/255;
        }
    }
    static boolean command(String cmd){return cmd.matches("01[0-9A-F]{2}")&&index(Integer.parseInt(cmd.substring(2),16))>=0;}
    static int cadence(int mode,int p,int mask){
        int i=index(p);
        if(i<0)return 0;
        if(mode==PERF)return p==52?1100:0;
        if(mode==FUEL)return p==52?230:p==68||p==35?300:0;
        if(mode==TUNE){
            switch(p){case 52:return 330;case 6:case 69:return 530;case 7:return 1650;case 68:case 35:return 570;default:return 0;}
        }
        if(mode==CUSTOM)return (mask&(1<<i))!=0?(i<6?1000:3500):0;
        if(mode==DAILY)return p==66||p==4||p==73?2000:p==47||p==70||p==1?6500:0;
        if(mode==CHECK)return p==1||p==66||p==6||p==7?1500:i<10?2700:5200;
        if(mode==LAB)return i<6?1400:i<10?2300:4600;
        return 0;
    }
    static long ttl(int pid){int i=index(pid);return i<0?Telemetry.ttl(pid):i<6?2600:i<10?5500:9000;}
    static String readiness(String hex){
        if("MULTI".equals(hex))return "Multiple replies with different readiness flags";
        if("CONFLICT".equals(hex))return "Conflicting MIL / count replies";
        if(hex==null||!hex.matches("[0-9A-F]{8}"))return "Unavailable";
        int b=Integer.parseInt(hex.substring(2,4),16);
        int c=Integer.parseInt(hex.substring(4,6),16),d=Integer.parseInt(hex.substring(6),16);
        if((b&8)!=0)return "Compression ignition · see raw flags";
        int total=Integer.bitCount(b&7)+Integer.bitCount(c);
        int incomplete=Integer.bitCount(b&(b>>4)&7)+Integer.bitCount(c&d);
        return total>0?(total-incomplete)+" of "+total+" supported checks complete":"No supported checks reported";
    }
    static String mil(Double d){return d==null?"—":((d.intValue()&128)==0?"Off":"ON")+" / "+(d.intValue()&127);}
    static String value(int p,Double d){
        if(d==null)return "—";
        if(p==1)return mil(d);
        return String.format(Locale.US,p==52||p==68?"%.3f":p==66?"%.2f":p==12||p==31||p==35?"%.0f":"%.1f",d);
    }
    // Extra reads run in a bounded share of transactions, never a second connection.
    static final class Planner {
        final long[] due=new long[EXTRA.length];
        final long[] cooldown=new long[EXTRA.length];
        int calls; boolean fastFuel;
        void reset(){Arrays.fill(due,0);calls=0;}
        int next(long now,int mode,int mask,boolean[] support,boolean grouped){
            if(mode==MIN)return -1;
            int stride=mode==PERF?4:mode==FUEL&&grouped?2:mode==DAILY?6:mode==LAB||mode==TUNE&&grouped&&!fastFuel?2:3;
            if(++calls<stride)return -1;
            int candidate=dueNow(now,mode,mask,support);
            if(candidate>=0)calls=0;
            return candidate;
        }
        int dueNow(long now,int mode,int mask,boolean[] support){
            int best=-1;long oldest=Long.MAX_VALUE;
            for(int i=0;i<EXTRA.length;i++){
                int p=EXTRA[i];
                if(support[p]&&cadence(mode,p,mask)>0&&cooldown[i]<=now&&due[i]<=now&&due[i]<oldest){oldest=due[i];best=i;}
            }
            return best;
        }
    }
}
