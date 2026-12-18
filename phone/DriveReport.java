package com.fortegt.obd;
import java.io.*;
import java.util.*;

/** Offline export, bounded histograms. Only numbers and fixed labels are rendered. */
final class DriveReport {
    private static final class Stats {
        final int[] bins=new int[10002];
        long n,first,last,maxGap,missing;
        double low=Double.POSITIVE_INFINITY,high=Double.NEGATIVE_INFINITY;
        void add(long time,double value){
            if(time<=last||Double.isNaN(value)||Double.isInfinite(value))return;
            if(n==0)first=time;
            else {maxGap=Math.max(maxGap,time-last);bins[(int)Math.min(10001,time-last)]++;}
            n++; last=time;
            low=Math.min(low,value);high=Math.max(high,value);
        }
        String rate(){return n<2?"—":fmt((n-1)*1000.0/(last-first))+" Hz";}
        String p95(){
            if(n<2)return "–";
            long target=(long)Math.ceil((n-1)*.95);
            for(int i=0;i<bins.length;i++)if((target-=bins[i])<=0)return i==10001?"&gt;10 s":i+" ms";
            return "–";
        }
        String row(String title){
            if(n==0)return missing==0?"":"<tr><td>"+title+"</td><td>0</td><td>—</td><td>—</td><td>—</td><td>"+missing+"</td><td>—</td><td>—</td></tr>";
            return "<tr><td>"+title+"</td><td>"+n+"</td><td>"+(n<2?"–":fmt((n-1)*1000.0/(last-first)))+
                "</td><td>"+p95()+"</td><td>"+(n<2?"—":maxGap+" ms")+"</td><td>"+missing+"</td><td>"+fmt(low)+"</td><td>"+fmt(high)+"</td></tr>";
        }
    }
    private static String fmt(double d){return String.format(Locale.US,"%.2f",d);}
    // Limit memory even on long drives. Preserve extrema and break lines on NA or expiry.
    private static final class Trace {
        final int[] top=new int[901],bottom=new int[901],last=new int[901];
        final boolean[] gap=new boolean[901];
        long prior=-1;
        void add(long t,int x,int y){
            if(t<=prior)return;
            if(prior<0||t-prior>Profiles.ttl(52))gap[x]=true;
            if(top[x]==0||y<top[x])top[x]=y;
            bottom[x]=Math.max(bottom[x],y);last[x]=y;prior=t;
        }
        String path(String color){
            StringBuilder b=new StringBuilder("<path fill='none' stroke='"+color+"' stroke-width='2.5' stroke-linecap='round' d='");
            for(int i=0;i<top.length;i++)if(top[i]>0){
                int x=i+73;
                b.append(gap[i]?"M":"L").append(x).append(" ").append(last[i])
                    .append("M").append(x).append(" ").append(top[i]).append("V").append(bottom[i]).append("M").append(x).append(" ").append(last[i]);
            }
            return b.append("'/>").toString();
        }
    }
    private static final String[] colors={"#ffbd63","#ff789d","#ac95ff","#68dff3","#e4ebf4"};
    private static final String[] labels={"Lambda review","Fuel gap","Slow / retry","Radio join / leave","Screen"};
    private static int marker(String event,String detail){
        switch(event){
            case "sample":{
                String[] s=detail.split(";");
                int p=Integer.parseInt(s[1]);
                if(!Profiles.fuelChannel(p))return -1;
                if(s[2].equals("NA"))return 1;
                return p!=35&&Profiles.excursion(Double.valueOf(s[2]))?0:-1;
            }
            case "slow_flush":case "slow_request":case "slow_tcm":case "retry":case "dct_retry":case "watchdog":return 2;
            case "viewer":return 3;
            case "screen":return 4;
            default:return -1;
        }
    }
    private static String chart(File[] files,Stats a,Stats b,int ratio)throws IOException{
        String title="<h2>Air / fuel ratio</h2><p>Lambda × "+Profiles.mix(1.,ratio)+" · fuel reference</p>";
        if(a.n+b.n==0)return title+"<p>No valid lambda samples. Choose Fueling or Tuner before recording.</p>";
        long origin=a.n==0?b.first:b.n==0?a.first:Math.min(a.first,b.first);
        long span=Math.max(1,Math.max(a.last,b.last)-origin);
        double lo=Math.min(a.low,b.low)*ratio/100.,hi=Math.max(a.high,b.high)*ratio/100.;
        double pad=Math.max(.25,(hi-lo)*.08);lo-=pad;hi+=pad;
        Trace measured=new Trace(),target=new Trace();
        boolean[][] marks=new boolean[labels.length][901];
        for(File f:files)try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){
            String line;
            while((line=in.readLine())!=null){
                if(line.startsWith("motion,")||line.startsWith("reply,")||line.startsWith("aux,"))continue;
                try{
                    String[] fields=line.split(",",5);DriveMetrics.validate(fields);
                    String detail=fields[4].replace("\"","");
                    int event=marker(fields[0],detail);
                    long stamp=Long.parseLong(fields[2]);
                    if(fields[0].equals("sample"))stamp=Long.parseLong(detail.split(";")[3]);
                    if(event>=0&&stamp>=origin&&stamp-origin<=span)marks[event][(int)Math.round(900.*(stamp-origin)/span)]=true;
                    if(!fields[0].equals("sample"))continue;
                    String[] v=detail.split(";");
                    int p=Integer.parseInt(v[1]);if(p!=52&&p!=68)continue;
                    Trace trace=p==52?measured:target;
                    if(v[2].equals("NA")){trace.prior=-1;continue;}
                    long t=Long.parseLong(v[3]);
                    if(t<origin||t-origin>span)continue;
                    trace.add(t,(int)Math.round(900.*(t-origin)/span),
                        18+(int)Math.round(240*(hi-Double.parseDouble(v[2])*ratio/100.)/(hi-lo)));
                }catch(RuntimeException ignored){ /* counted in the first pass */ }
            }
        }
        StringBuilder svg=new StringBuilder(title);
        svg.append("<p style='color:#54ebee'>Measured · ").append(a.n).append(" samples &nbsp; <span style='color:#ff74aa'>Commanded · ").append(b.n)
           .append(" samples</span></p><svg role='img' aria-label='Measured and commanded AFR by time' viewBox='0 0 1000 403' width='100%' fill='#becce2' font-size='20'>");
        for(int k=0;k<=4;k++){
            int y=18+60*k;
            svg.append("<text x='1' y='").append(y+6).append("'>").append(fmt(hi-k*(hi-lo)/4))
               .append("</text><path stroke='#384764' d='M73 ").append(y).append("H973'/>");
            svg.append("<text text-anchor='"+(k==4?"end":k==0?"start":"middle")+"' x='").append(73+225*k).append("' y='294'>").append(fmt(span*k/4000.)).append(" s</text>");
        }
        if(b.n>0)svg.append(target.path("#ff74aa"));
        if(a.n>0)svg.append(measured.path("#54ebee"));
        for(int k=0;k<labels.length;k++){
            int y=316+k*17;
            svg.append("<text x='1' y='").append(y+5).append("' font-size='14' fill='").append(colors[k]).append("'>").append(k+1).append("</text>");
            svg.append("<path stroke='#283344' d='M73 ").append(y).append("H973'/><path stroke='").append(colors[k]).append("' stroke-width='3' d='");
            for(int i=0;i<901;i++)if(marks[k][i])svg.append("M").append(i+73).append(" ").append(y-6).append("v12");
            svg.append("'/>");
        }
        svg.append("</svg><p>");
        for(int k=0;k<labels.length;k++)svg.append("<span style='color:").append(colors[k]).append("'>").append(k+1).append(" · ").append(labels[k]).append("</span> &nbsp; ");
        return svg.append("</p><p>Seconds from first fuel sample. Gaps indicate unavailable data. Lines join independent readings.</p>").toString();
    }
    static String generate(File[] files)throws IOException{
        Stats[] pid=new Stats[256];for(int p:Profiles.ALL)pid[p]=new Stats();
        Stats gps=new Stats(),boost=new Stats();
        long baroAt=0;double baro=0;int fallback=0,viewers=0,drops=0,invalid=0;
        int endpoints=0, missingReplies=0;
        int retries=0,flushes=0,slow=0,slowTcm=0,reviews=0,leaves=0,screen=0,peak=0,recovered=0,tcmRetries=0;
        Stats gears=new Stats();
        boolean ended=false, interrupted=false;
        String capture="Unknown";
        int ratio=1470;
        for(File f:files)try(BufferedReader in=new BufferedReader(new InputStreamReader(new FileInputStream(f),"UTF-8"))){
            String line;
            while((line=in.readLine())!=null){
                if(line.startsWith("event,"))continue;
                try{
                    String[] fields=line.split(",",5);DriveMetrics.validate(fields);
                    drops=Math.max(drops,Integer.parseInt(fields[3]));
                    String detail=fields[4].replace("\"","");

                    switch(fields[0]){
                        case "app_version":{
                            String prefix="GT Performance phone ";
                            if(capture.equals("Unknown")&&detail.startsWith(prefix)){
                                String version=detail.substring(prefix.length());
                                if(version.matches("[0-9]{1,4}(\\.[0-9]{1,4}){2}"))capture=version;
                            }
                            break;
                        }
                        case "config":{
                            String version=detail.split(";",2)[0];
                            if(version.matches("[0-9]{1,4}(\\.[0-9]{1,4}){2}"))capture=version;
                            break;
                        }
                        case "fuel_gap":{
                            String[] reason=detail.split(";",2);
                            if(reason.length==2){
                                if(reason[1].startsWith("endpoint_")||"sentinel".equals(reason[1]))endpoints++;
                                else if("no_data".equals(reason[1])||"invalid_reply".equals(reason[1]))missingReplies++;
                            }
                            break;
                        }
                        case "fuel":int ref=Integer.parseInt(detail);if(Profiles.validRatio(ref))ratio=ref;else invalid++;break;
                        case "sample":{
                            String[] values=detail.split(";");
                            int p=Integer.parseInt(values[1]);
                            if(values[2].equals("NA")){pid[p].missing++;if(p==51)baroAt=0;break;}
                            double value=Double.parseDouble(values[2]);long time=Long.parseLong(values[3]);
                            if((p==52||p==68)&&Profiles.excursion(value))reviews++;
                            pid[p].add(time,value);
                            if(p==51){baroAt=time;baro=value;}
                            if(p==11&&baro>0&&baroAt>0&&time>=baroAt&&time-baroAt<=Telemetry.ttl(51))boost.add(time,value-baro);
                            break;
                        }
                        case "aux":
                            String[] a=detail.split(";");
                            if(a[0].equals("GPS_MPH"))gps.add(Long.parseLong(a[1]),Double.parseDouble(a[2]));
                            break;
                        case "dct":gears.add(Long.parseLong(detail.split(";")[0]),1);break;
                        case "retry":retries++;break;
                        case "slow_flush":flushes++;break;
                        case "slow_request":slow++;break;
                        case "slow_tcm":slowTcm++;break;
                        case "dct_retry":tcmRetries++;break;
                        case "dct_recovery":recovered++;break;
                        case "screen":screen++;break;
                        case "queue_peak":peak=Math.max(peak,Integer.parseInt(detail));break;
                        case "fallback":fallback++;break;
                        case "viewer":if(detail.equals("attached"))viewers++;else if(detail.equals("left"))leaves++;break;
                        case "end":ended=true;break;
                        case "interrupted":interrupted=true;break;
                    }
                }catch(RuntimeException bad){invalid++;}
            }
        }
        StringBuilder b=new StringBuilder("<!doctype html><meta charset=utf-8><meta name=viewport content='width=device-width,initial-scale=1'><title>GT Performance</title>"+
            "<style>body{background:#0c1120;color:#edf6ff;font:16px system-ui;margin:6vw;max-width:900px}h1,th{color:#65e9eb}small{color:#ff789d}table{width:100%;border-collapse:collapse;text-align:right}td,th{padding:.65em .4em;border-bottom:1px solid #30384c}td:first-child,th:first-child{text-align:left}</style>"+
            "<small>GT PERFORMANCE &nbsp; / &nbsp; DRIVE REPORT</small><h1>Drive review</h1>");
        b.append("<p>Phone build ").append(capture).append("</p>");
        b.append(ended?"Session closed":interrupted?"Recording interrupted · storage limit":"Partial session").append(" · ").append(viewers).append(" radio joins · ").append(fallback)
            .append(" group fallbacks · ").append(ended||interrupted?"":"at least ").append(drops).append(" dropped rows · ").append(invalid).append(" unreadable rows");
        b.append("<h2>Connection quality and refresh</h2><p>RPM ").append(pid[12].rate()).append(" · MAP ").append(pid[11].rate())
            .append(" · Speed ").append(pid[13].rate()).append(" · DCT ").append(gears.rate())
            .append("</p><p>Measured λ ").append(pid[52].rate()).append(" · Target λ ").append(pid[68].rate())
            .append(" · Rail ").append(pid[35].rate()).append("</p><p>Radio exits ").append(leaves).append(" · Startup retries ").append(retries)
            .append(" · Requests ≥350 ms ").append(slow).append(" · TCM cycles ≥350 ms ").append(slowTcm)
            .append(" · TCM retries ").append(tcmRetries).append(" · Replies recovered ").append(recovered)
            .append(" · Storage flushes ≥100 ms ").append(flushes).append(" · Screen observations ").append(screen).append(" · Peak queue ").append(peak)
            .append("</p><p>Longest DCT interval ").append(gears.n>1?gears.maxGap+" ms":"—")
            .append("</p><p>Fuel gaps ").append(pid[52].missing+pid[68].missing+pid[35].missing)
            .append(" · Endpoint events ").append(endpoints).append(" · Missing or invalid reply events ").append(missingReplies)
            .append(" · Lambda review flags ").append(reviews).append(" (outside 0.70–1.20). Flags preserve raw values. These are review cues, not fault codes.</p>");
        b.append(chart(files,pid[52],pid[68],ratio));
        b.append("<div style='overflow:auto'><table><tr><th>Signal</th><th>Count</th><th>Hz</th><th>95% gap</th><th>Max gap</th><th>NA</th><th>Min</th><th>Max</th></tr>");
        for(int i=0;i<Obd.PIDS.length;i++)b.append(pid[Obd.PIDS[i]].row(Obd.NAMES[i]));
        for(int p:Profiles.EXTRA)if(p!=1)b.append(pid[p].row(Profiles.name(p)));
        return b.append(boost.row("ECU boost psi")).append(gps.row("Phone GPS mph")).append("</table></div><p>Rates use distinct recorded samples. For 95% of intervals the gap was at or below the listed time. Missing channels have no usable samples.</p><p>ECU boost uses manifold pressure minus the latest valid barometer reading. A piggyback can affect this reading. GPS speed is independent. No route is stored.</p>").toString();
    }
}

