package com.fortegt.obd;

import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;

public final class Release515Check {
    private static String firstAtIdle(){
        return DctCheck.elm(DctCheck.rawPark.replace("C40D01000000","C40D01000101"));
    }

    private static void autoStart()throws Exception{
        DctCheck.Fake f=new DctCheck.Fake();
        f.check=new Dct(f,()->f.now,(e,v)->{},f.t,true);
        f.tick(0,0);f.tick(0,0);
        assert f.cmds.isEmpty()&&!f.check.disabled;
        f.tick(0);f.tick(0);f.tick(0);
        assert f.t.transmission(f.now).current==0;
        assert f.cmds.stream().filter(Dct.READ::equals).count()==3;

        DctCheck.Fake moving=new DctCheck.Fake();
        moving.check=new Dct(moving,()->moving.now,(e,v)->{},moving.t,true);
        moving.tick(0,0);moving.tick(1);
        assert moving.check.disabled&&moving.cmds.isEmpty();

        DctCheck.Fake keyOn=new DctCheck.Fake();
        keyOn.check=new Dct(keyOn,()->keyOn.now,(e,v)->{},keyOn.t,true);
        for(int i=0;i<39;i++)keyOn.tick(0,0);
        assert keyOn.check.disabled&&keyOn.cmds.isEmpty();

        DctCheck.Fake stopped=new DctCheck.Fake();
        stopped.payload=firstAtIdle();
        for(int i=0;i<5;i++)stopped.tick(0);
        assert stopped.check.passes==3&&stopped.t.transmission(stopped.now)==null;
        stopped.payload=DctCheck.parked;stopped.tick(0);stopped.tick(0);
        stopped.payload=firstAtIdle();stopped.tick(0);
        assert stopped.t.transmission(stopped.now)==null;
        stopped.tick(0);
        assert stopped.t.gear(stopped.now)==1;
        stopped.now+=Dct.TTL+1;
        assert stopped.t.transmission(stopped.now)==null;
        stopped.tick(0);stopped.tick(0);
        assert stopped.t.transmission(stopped.now)==null;

        stopped.payload=DctCheck.parked;stopped.tick(0);stopped.tick(0);
        stopped.payload=firstAtIdle();stopped.tick(0);stopped.tick(0);
        assert stopped.t.gear(stopped.now)==1;
        stopped.payload="NO DATA";stopped.tick(0);
        stopped.payload=firstAtIdle();stopped.now+=600;stopped.tick(0);stopped.tick(0);
        assert stopped.t.transmission(stopped.now)==null;

        stopped.payload=DctCheck.parked;stopped.tick(0);stopped.tick(0);
        stopped.payload=firstAtIdle();stopped.tick(0);stopped.tick(0);
        assert stopped.t.gear(stopped.now)==1;
        stopped.now+=800;
        stopped.t.put(12,700.0,stopped.now);stopped.t.put(13,0.0,stopped.now-801);
        stopped.check.poll();
        stopped.tick(0);stopped.tick(0);
        assert stopped.t.transmission(stopped.now)==null;
        System.out.println("PASS automatic ignition wait, moving/timeout gates, ambiguous first, stale/missing input and recovery");
    }

    private static void parkedDrive(String root)throws Exception{
        List<String> rows=Files.readAllLines(Paths.get(root,"parked-retest-0514.tsv"),StandardCharsets.US_ASCII);
        DctCheck.Fake f=new DctCheck.Fake();
        DriveStream phone=new DriveStream("00000000-0000-0000-0000-000000000000",f.t);
        phone.extended=true;
        ByteArrayOutputStream header=new ByteArrayOutputStream();
        phone.header(new DataOutputStream(header));
        Telemetry radio=new Telemetry();
        DriveStream receiver=DriveStream.readHeader(DctCheck.stream(header.toByteArray()),radio);
        assert receiver.extended;
        int shownAtStop=0,longStop=0,longStopFirst=0,seenReverse=0,seenNeutral=0;
        for(int i=1;i<rows.size();i++){
            String[] row=rows.get(i).split("\t");
            long elapsed=Long.parseLong(row[0]);
            long observation=20000+elapsed;
            f.now=observation-(i==1?75:30);
            f.t.put(12,Double.valueOf(row[1]),observation-Long.parseLong(row[2]));
            f.t.put(13,Double.valueOf(row[3]),observation-Long.parseLong(row[4]));
            f.payload=DctCheck.elm(row[6]);
            f.check.poll();
            DriveStream.Frame frame=new DriveStream.Frame(DctCheck.stream(phone.snapshot(f.now,i)),i,true);
            receiver.apply(frame,f.now+20,20,(e,v)->{});
            Dct.Sample sample=radio.transmission(f.now+20);
            if(row[5].equals("dct_stationary_first")&&sample!=null&&sample.current==1)shownAtStop++;
            if(elapsed>=70002&&elapsed<99335){
                longStop++;
                if(sample!=null&&sample.current==1)longStopFirst++;
                if(longStop==1)assert sample==null;
                assert Double.parseDouble(row[3])==0;
            }
            if(elapsed==48786)assert sample!=null&&sample.current==14;
            if(elapsed==99335)assert sample!=null&&sample.current==0;
            if(elapsed==121293)assert sample==null;
            if(sample!=null&&sample.current==14)seenReverse++;
            if(sample!=null&&sample.current==0)seenNeutral++;
        }
        assert rows.size()==442&&longStop==64;
        assert longStopFirst==63 : "Expected 63 first-gear frames, got "+longStopFirst;
        assert shownAtStop>longStopFirst&&seenReverse>0&&seenNeutral>0;
        System.out.println("PASS 441 recorded TCM responses through phone and V6 radio path. First shown on "+
            shownAtStop+" previously suppressed observations, including "+longStopFirst+"/"+longStop+" in the longest stop.");
    }

    public static void main(String[] args)throws Exception{
        autoStart();
        parkedDrive(System.getProperty("forte.fixtures","test/fixtures"));
    }
}
