package com.fortegt.obd;
import java.nio.file.*;
import java.util.*;
import java.io.*;
import java.util.zip.*;
import java.nio.charset.StandardCharsets;

public final class RoadReplay {
    private static final Map<String,Integer> totals=new TreeMap<>();
    private final Map<Integer,Double> decoded=new HashMap<>();
    private final Telemetry t=new Telemetry();
    private final String id;
    private Dct.Sample last;
    private boolean agreedStatus;
    private static void count(String k){totals.merge(k,1,Integer::sum);}
    private static void check(boolean passed,String what){
        if(!passed)throw new AssertionError(what);
    }
    private final Telemetry radio=new Telemetry();
    private DriveStream source,sink;
    private int packet;
    private boolean firstTcm=true;
    RoadReplay(String label)throws Exception{
        id=label;
        boolean[] support=new boolean[256];
        for(int p:Profiles.ALL)support[p]=true;
        t.configure(support,"00: 00000000");
        if(id.startsWith("phone")){
            source=new DriveStream("00000000-0000-0000-0000-000000000000",t);
            source.extended=true;
            ByteArrayOutputStream header=new ByteArrayOutputStream();
            source.header(new DataOutputStream(header));
            sink=DriveStream.readHeader(DctCheck.stream(header.toByteArray()),radio);
        }
    }
    void raw(String cmd,String answer)throws Exception{
        decoded.clear();agreedStatus=false;
        if(answer.isEmpty())return;
        String raw=answer.replace('|','\r');
        if(cmd.equals(Dct.READ)||cmd.equals(Dct.SHORT)){
            last=Dct.parse(raw,10000);
            if(last==null){count("TCM rejected");return;}
            count("TCM decoded");
            if(last.current!=last.next)count("TCM different current and next");
            if(last.current==1&&last.next==1)count("TCM first first");
            // Inject at the parser boundary only. Park qualification is tested in Release511Check.
            if(firstTcm){
                firstTcm=false;
                DctCheck.Fake f=new DctCheck.Fake();f.payload=raw;
                f.tick(0);
                check(f.t.dct==null,"published first block without validation");
                if(f.t.relayLabel(f.now).equals("Check Park")){
                    count("first TCM reply requests Park recheck");
                    f.tick(0);f.tick(0);f.tick(0);f.tick(0);
                    check(f.check.disabled&&f.t.dct==null,"repeated mismatch published");
                }
            }
            Telemetry isolated=new Telemetry();
            isolated.acceptDct(last);
            check(isolated.transmission(10000)==last&&isolated.transmission(11501)==null,"TCM expiry");
            check(Dct.parse(raw.toUpperCase(Locale.US).trim().replaceFirst("[^\\r\\n]+$",""),10000)==null,"accepted truncated TCM");
            return;
        }
        int g=Arrays.asList(ScanLoop.CMD).indexOf(cmd);
        if(g>=0||cmd.equals(ScanLoop.BUNDLE)){
            int[] p=g<0?new int[]{12,11,13,17,98}:ScanLoop.GROUP[g];
            Double[] v=g<0?ScanLoop.decodeBundle(raw):ScanLoop.decode(g,raw,g==3);
            if(v==null){count("group unavailable");return;}
            for(int i=0;i<p.length;i++)decoded.put(p[i],v[i]);
            if(g==3&&v[0]==null&&v[1]!=null)count("target missing with rail retained");
        }else if(cmd.matches("01[0-9A-F]{2}")){
            int p=Integer.parseInt(cmd.substring(2),16);
            if(!t.supports(p))return;
            Double v;
            if(p==1){
                Obd.Monitor status=Obd.monitor(raw);v=status.status;
                agreedStatus="MULTI".equals(status.readiness)&&v!=null&&v==0&&
                        (raw.trim().equals("41010007E500\r410100040000")||
                         raw.trim().equals("410100040000\r41010007E500"));
            }
            else if(Profiles.index(p)>=0)v=Profiles.decode(p,Obd.payload(raw,p,Profiles.length(p)));
            else v=Obd.decode(p,Obd.payload(raw,p,p==12||p==99?2:p==164?4:1));
            decoded.put(p,v);
        }else return;
        count("engine replies evaluated");
        for(int p:new int[]{52,68})if(decoded.containsKey(p)){
            String hex=raw.trim().replace(" ","");
            if(hex.matches("41(34|44)(FFFF|0000).*")){
                check(decoded.get(p)==null,"lambda endpoint displayed");
                count("lambda endpoints blanked");
            }
        }
    }
    void send(long at)throws Exception{
        byte[] bytes=source.snapshot(at,++packet);
        DriveStream.Frame f=new DriveStream.Frame(DctCheck.stream(bytes),packet,true);
        sink.apply(f,at+40,40,(e,v)->{});
        count("virtual relay packets");
    }
    void sample(String[] r)throws Exception{
        long at=Long.parseLong(r[1]);int p=Integer.parseInt(r[2]);
        if(!t.supports(p)){count("unsupported historical PID");return;}
        Double v=r[3].equals("NA")?null:Double.valueOf(r[3]);
        if(id.startsWith("phone")){
            if(decoded.containsKey(p)){
                Double x=decoded.remove(p);
                if(!Objects.equals(x,v)&&(x==null||v==null||Math.abs(x-v)>0.00001)){
                    if(p==1&&v==null&&agreedStatus)count("legacy missing status now resolved from two matching status bytes");
                    else {count("changed PID "+p);
                    if(totals.get("changed PID "+p)<3)System.out.println(id+" PID "+p+" new "+x+" saved "+v);}
                }else count("phone values reproduced");
                v=x;
            }else count("unpaired phone values");
        }
        if(source==null)t.put(p,v,at);
        else {
            source.publish(p,v,at,null,"");
            send(at);
            check(Objects.equals(v,radio.get(p,at+40)),id+" relay PID "+p+" at "+at);
        }
        check(Objects.equals(v,t.get(p,at))&&t.get(p,at+Profiles.ttl(p)+1)==null,"value/expiry "+id);
        if(p==52||p==68){
            if(v==null)check(Profiles.mix(v,1470).equals("—"),"missing AFR");
            else{
                check(Math.abs(Double.parseDouble(Profiles.mix(v,1470))-14.7*v)<.00501,"AFR");
                if(v<.7||v>1.2){check(t.fuelState(p,at).contains("Review"),"excursion");count("review flags");}
            }
        }
        if(p==11){
            Double b=t.get(51,at);
            check(Objects.equals(t.boost(at),v==null||b==null||b<=0?null:Double.valueOf(v-b)),"boost");
        }
        count("sample expiry "+id.split("-")[0]);
    }
    void event(String[] r)throws Exception{
        switch(r[0]){
        case "R":raw(r[1],r[2]);break;
        case "S":sample(r);break;
        case "D":
            check(last!=null&&Dct.gear(last.current).equals(r[2])&&Dct.gear(last.next).equals(r[3])
                &&last.rpm==Double.parseDouble(r[4])&&last.odd==Double.parseDouble(r[5])&&last.even==Double.parseDouble(r[6]),"TCM mismatch "+id);
            long at=Long.parseLong(r[1]);
            t.acceptDct(Dct.decode(last.raw,at));t.dctState="TCM live";
            send(at);
            Dct.Sample received=radio.transmission(at+40);
            check(received!=null&&Arrays.equals(last.raw,received.raw),"relay gear");
            count("TCM published records matched");break;
        case "F":
            double x=Double.parseDouble(r[2]);
            Double v=FactoryValues.decode(Integer.parseInt(r[1]),x);
            if(v!=null)check(v==x,"factory scaling");
            count(v==null?"factory filtered":"factory accepted");break;
        default:throw new AssertionError(r[0]);
        }
    }
    static void export(Path dir)throws Exception{
        Path tmp=Files.createTempFile(dir,"virtual",".zip");
        try{
            try(OutputStream out=Files.newOutputStream(tmp)){DriveLog.zip(dir.toFile(),out);}
            try(ZipFile z=new ZipFile(tmp.toFile())){
                for(String name:new String[]{"Summary.txt","Drive-Lab.html","Drive-review.html","Telemetry.csv"})
                    check(z.getEntry(name)!=null&&z.getEntry(name).getSize()>0,"export "+name);
                for(File file:DriveLog.parts(dir.toFile())){
                    ZipEntry e=z.getEntry(dir.getFileName()+"/"+file.getName());
                    CRC32 crc=new CRC32();crc.update(Files.readAllBytes(file.toPath()));
                    check(e!=null&&e.getSize()==file.length()&&e.getCrc()==crc.getValue(),"lost journal bytes");
                }
            }
            count("re-exported drives");
        }finally{Files.deleteIfExists(tmp);}
    }
    public static void main(String[] args)throws Exception{
        Locale.setDefault(Locale.US);
        Path root=Paths.get(args[0]);
        try(BufferedReader in=Files.newBufferedReader(root.resolve("events.tsv"),StandardCharsets.UTF_8)){
            RoadReplay session=null;
            for(String line;(line=in.readLine())!=null;){
                String[] r=line.split("\t",-1);
                if(r[0].equals("B"))session=new RoadReplay(r[1]);else session.event(r);
            }
        }
        totals.forEach((k,v)->System.out.println(k+" = "+v));
        try(DirectoryStream<Path> drives=Files.newDirectoryStream(root,"phone-*")){
            for(Path d:drives)export(d);
        }
        System.out.println("Verified journal exports = "+totals.get("re-exported drives"));
        check(totals.getOrDefault("phone values reproduced",0)>0,"empty corpus");
        check(totals.keySet().stream().noneMatch(k->k.startsWith("changed PID")),"inspect changed decodes");
    }
}
