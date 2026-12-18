package com.fortegt.obd;
import java.io.*;
import java.util.*;
/** Bounded memory, no interpolation. Flush a row after same-time MAP has arrived. */
final class DriveMetrics {
    static final int[] COL={12,11,51,13,17,69,14,52,68,6,7,35,5,15,98,99,66,4,73};
    static final String HEAD="phone_elapsed_ms,mode,rpm,map_psia,baro_psia,mph,abs_tps_pct,rel_tps_pct,advance_deg,measured_lambda,commanded_lambda,stft_pct,ltft_pct,rail_psi,coolant_f,iat_f,torque_pct,reference_nm,module_v,load_pct,pedal_d_pct,ecu_boost_psi,afr_at_14_7,engine_hp_est";
    private final Double[] v=new Double[256];
    private final long[] at=new long[256];
    private final double[] sums=new double[256];
    private final int[] count=new int[256];
    private final Double[] high=new Double[256];
    private Double peak,power;
    private int invalid,motion,joins,drops,falls,rows;
    private boolean closed, interrupted;
    private long pending=-1,first=-1,end,lastSpeed=-1;
    private double miles,previous;
    private int ratio=1470;
    private String note="";
    private String profile="Legacy",readiness="",tag="Unspecified";
    private final Set<String> modes=new LinkedHashSet<>();
    private final Writer out;
    private final int[] motionCounts=new int[32];
    private final long[] motionStart=new long[32],motionStop=new long[32];
    private double maxLinear=0;
    private void motion(String detail){
        String[] a=detail.replace("\"","").split(";");
        int type=Integer.parseInt(a[0]);long stamp=Long.parseLong(a[1]);
        if(type<0||type>=32||stamp<=motionStop[type])return;
        if(motionCounts[type]++==0)motionStart[type]=stamp;
        motionStop[type]=stamp;motion++;
        if(type==10&&a.length>=6){
            double x=Double.parseDouble(a[3]),y=Double.parseDouble(a[4]),z=Double.parseDouble(a[5]);
            if(Double.isFinite(x+y+z))maxLinear=Math.max(maxLinear,Math.sqrt(x*x+y*y+z*z)/9.80665);
        }
    }
    String motionSummary(){
        StringBuilder s=new StringBuilder();
        for(int i=0;i<32;i++)if(motionCounts[i]>1){
            String name=i==1?"Accelerometer":i==2?"Magnetic":i==4?"Gyro":i==6?"Air pressure":i==9?"Gravity":i==10?"Linear":i==11?"Rotation":"Sensor "+i;
            s.append("\n").append(name).append("   ").append(dec((motionCounts[i]-1)*1e9/(motionStop[i]-motionStart[i]))).append(" Hz");
        }
        if(motionCounts[10]>0)s.append("\nPhone linear peak magnitude   ").append(dec(maxLinear)).append(" g (all axes)");
        return s.toString();
    }
    private DriveMetrics(Writer o){out=o;}
    private Double get(int p,long t){
        return v[p]!=null&&at[p]<=t&&t-at[p]<=Profiles.ttl(p)?v[p]:null;
    }
    private void flush()throws IOException{
        if(pending<0)return;
        long t=pending;pending=-1;
        if(get(12,t)==null)return;
        Double m=get(11,t),b=get(51,t),l=get(52,t),hp=null;
        Double boost=m!=null&&b!=null&&b>0?m-b:null;
        if(v[12]>0&&get(98,t)!=null&&get(99,t)!=null&&v[98]>0&&v[99]>0&&t-at[98]<=250){
            hp=v[98]*v[99]*v[12]/712090.9;
            if(power==null||hp>power)power=hp;
        }
        rows++;
        if(out==null)return;
        out.write(t+","+profile);
        for(int p:COL)cell(get(p,t));
        cell(boost);cell(l==null?null:l*14.7);cell(hp);
        for(int p:COL)cell(get(p,t)==null?null:t-at[p]);
        cell(ratio/100.);cell(l==null?null:l*ratio/100.);Double target=get(68,t);cell(target==null?null:target*ratio/100.);
        out.write("\n");
    }
    private void cell(Number n)throws IOException{out.write(",");if(n!=null)out.write(n.toString());}
    static void validate(String[] fields){
        if(fields.length!=5||fields[0].isEmpty()||Long.parseLong(fields[1])<0||
           Long.parseLong(fields[2])<0||Integer.parseInt(fields[3])<0)throw new IllegalArgumentException();
        String detail=fields[4];
        if(fields[0].equals("end")||fields[0].equals("segment")){
            if(!detail.isEmpty())throw new IllegalArgumentException();
            return;
        }
        if(fields[0].equals("drive")&&detail.matches("[a-f0-9-]{36}"))return;
        if(detail.length()<2||detail.charAt(0)!='"'||detail.charAt(detail.length()-1)!='"')
            throw new IllegalArgumentException();
        if(fields[0].equals("sample")){
            String[] v=detail.substring(1,detail.length()-1).split(";",-1);
            if(v.length!=4||Long.parseLong(v[0])<0||Long.parseLong(v[3])<0)throw new IllegalArgumentException();
            int pid=Integer.parseInt(v[1]);
            boolean known=false;
            for(int p:Profiles.ALL)if(p==pid){known=true;break;}
            if(!known||!v[2].equals("NA")&&!Double.isFinite(Double.parseDouble(v[2])))throw new IllegalArgumentException();
        }
    }
    private void line(String line)throws IOException{
        if(line.startsWith("event,"))return;
        String[] r=line.split(",",5);validate(r);
        long time=Long.parseLong(r[2]);if(first<0)first=time;end=time;
        drops=Math.max(drops,Integer.parseInt(r[3]));
        if(r[0].equals("motion")){motion(r[4]);return;}
        String[] f=r[4].replace("\"","").split(";");
        switch(r[0]){
            case "fuel":int value=Integer.parseInt(f[0]);if(!Profiles.validRatio(value))throw new IllegalArgumentException();ratio=value;break;
            case "note":note=Profiles.note(f[0]);break;
            case "tag":if(f[0].matches("RaceChip S map [1-7]|N75 calibration"))tag=f[0];for(String name:Profiles.TAGS)if(name.equals(f[0]))tag=name;break;
            case "profile":flush();if(f[0].matches("N75|Daily|Minimal")){profile=f[0];modes.add(profile);}for(String label:Profiles.LABEL)if(label.equals(f[0])){profile=label;modes.add(label);}break;
            case "viewer":if(f[0].equals("attached"))joins++;break;
            case "fallback":falls++;break;
            case "end":closed=true;break;
            case "interrupted":interrupted=true;break;
            
            case "readiness":readiness=f[0].matches("[0-9A-F]{8}|MULTI|CONFLICT")?f[0]:"";break;
            case "sample":
                int p=Integer.parseInt(f[1]);long t=Long.parseLong(f[3]);
                if(t>pending||p==12)flush();
                Double d=f[2].equals("NA")?null:Double.valueOf(f[2]);
                if(d!=null&&(d.isNaN()||d.isInfinite()))throw new NumberFormatException();
                v[p]=d;at[p]=t;if(d==null){if(p==13)lastSpeed=-1;break;}
                if(p==12)pending=t;
                if(p==13){
                    if(lastSpeed>=0&&t>lastSpeed&&t-lastSpeed<=1500)miles+=(previous+d)*.5*(t-lastSpeed)/3600000;
                    lastSpeed=t;previous=d;
                }
                if(p==11&&get(51,t)!=null&&v[51]>0){
                    double diff=d-v[51];if(peak==null||diff>peak)peak=diff;
                }
                count[p]++;sums[p]+=d;if(high[p]==null||d>high[p])high[p]=d;
        }
    }
    private static String dec(Double n){return n==null?"—":String.format(Locale.US,"%.2f",n);}
    private String avg(int p){return count[p]==0?"—":dec(sums[p]/count[p]);}
    String summary(){
        return tag+(note.isEmpty()?"":" / "+note)+"   ·   AFR ref "+Profiles.mix(1.,ratio)+"   ·   "+(closed?"Closed":interrupted?"Interrupted · storage limit":"Partial")+"   ·   "+(first<0?0:(end-first)/1000)+" s   ·   "+(lastSpeed<0?"—":dec(miles))+" mi est.\n"+
        (modes.isEmpty()?"Legacy / no profile":modes.toString())+"\nPeak RPM "+dec(high[12])+"   ·   MPH "+dec(high[13])+
        "\nPeak ECU boost "+dec(peak)+" psi   ·   Phone HP est. "+dec(power)+
        "\nMean STFT / LTFT   "+avg(6)+" / "+avg(7)+" %\nMean measured lambda   "+avg(52)+
        "\nMean coolant / intake   "+avg(5)+" / "+avg(15)+" °F\nLatest MIL / count   "+Profiles.mil(v[1])+
        (readiness.isEmpty()?"":"   ·   01 "+readiness+"\n"+Profiles.readiness(readiness))+
        "\nRPM rows "+rows+"   ·   Motion "+motion +motionSummary()+
        "\nRadio joins "+joins+"   ·   Fallbacks "+falls+"\nDropped "+dropCount()+"   ·   Unreadable "+invalid;
    }
    private String dropCount(){return (closed||interrupted?"":"at least ")+drops;}
    /** Deliberate allowlist. No notes, tags, dates, coordinates or raw records. */
    String shareOverview(){
        long duration=first<0?0:Math.max(0,(end-first)/1000);
        return "Recorded duration: "+duration+" s\n"+
            "Peak engine speed: "+dec(high[12])+" rpm\n"+
            "Peak OBD speed: "+dec(high[13])+" mph\n"+
            "Peak ECU boost estimate: "+dec(peak)+" psi\n"+
            "Mean measured lambda: "+avg(52)+"\n"+
            "RPM snapshots: "+rows+" · Dropped journal entries: "+dropCount();
    }
    Map<String,Double> leaderboardPeaks(){
        Map<String,Double> result=new LinkedHashMap<>();
        if(!closed||interrupted)return result;
        if(high[13]!=null&&high[13]>=1&&high[13]<=150)result.put("topSpeed",high[13]);
        if(peak!=null&&peak>=0.1&&peak<=60)result.put("boost",peak);
        if(high[12]!=null&&high[12]>=1&&high[12]<=12000)result.put("rpm",high[12]);
        if(power!=null&&power>=1&&power<=1800)result.put("engineHp",power);
        return result;
    }
    static DriveMetrics analyze(File[] parts,Writer out)throws IOException{
        DriveMetrics m=new DriveMetrics(out);
        if(out!=null){
            out.write(HEAD);for(int p:COL)out.write(String.format(Locale.US,",pid_%02X_age_ms",p));out.write(",stoich_afr,measured_afr,commanded_afr\n");
        }
        for(File f:parts)try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){
            String line;while((line=in.readLine())!=null)try{m.line(line);}catch(RuntimeException bad){m.invalid++;}
        }
        m.flush();if(out!=null)out.flush();return m;
    }
}
