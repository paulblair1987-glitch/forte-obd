package com.fortegt.obd;

import java.nio.file.Files;
import java.io.File;
import java.util.*;
import java.nio.charset.StandardCharsets;
public final class Release511Check {
    private static final String FIRST="7E910316201A4FFFFFF\r7E921800AF400230000\r7E92200000042120AF4\r7E9230AF4C50E080701\r7E92401F0FDC0FF0040\r7E925003E0000000000\r7E92600000000000000\r7E92700AAAAAAAAAAAA\r";
    // Three classic replies from 0.5.12 at 16:26, in capture order.
    private static final String[] PARKED_FIRST={
        "7E910316201A4FFFFFF|7E921800AF600250000|7E92200000042120AF6|7E9230AF6BF11080701|7E92401F0FDC0FF0047|7E92500430000000000|7E92600000000000000|7E92700AAAAAAAAAAAA",
        "7E910316201A4FFFFFF|7E921800AF000250000|7E92200000042120AF0|7E9230AF0BF10080701|7E92401F0FDC0FF0047|7E92500430000000000|7E92600000000000000|7E92700AAAAAAAAAAAA",
        "7E910316201A4FFFFFF|7E921800AC000250000|7E92200000042120AC0|7E9230AC0BE12080701|7E92401F0FDC0FF0047|7E92500430000000000|7E92600000000000000|7E92700AAAAAAAAAAAA",
    };
    public static void main(String[] args)throws Exception{
        Dct.Sample captured=Dct.parse(FIRST,0);
        assert captured.current==1&&captured.next==1&&captured.rpm==701;
        DctCheck.Fake f=new DctCheck.Fake();
        double[] engineRpm={690,697.5,710};
        for(int i=0;i<PARKED_FIRST.length;i++){
            f.payload=PARKED_FIRST[i].replace('|','\r');
            f.tick(0,engineRpm[i]);
            assert f.check.passes==i+1&&f.t.dct==null&&!f.check.disabled;
        }
        assert f.t.relayLabel(f.now).equals("TCM ready");
        assert Collections.frequency(f.cmds,Dct.READ)==3;
        f.tick(10);
        assert f.t.gear(f.now)==1&&f.t.relayLabel(f.now).equals("Phone DCT");
        f.tick(0);
        assert f.t.gear(f.now)==null&&f.t.relayLabel(f.now).equals("TCM ready");

        String shaftMoving=FIRST.replace("7E9230AF4","7E9230025");
        f=new DctCheck.Fake();f.payload=shaftMoving;
        f.tick(0);assert !f.check.disabled&&f.check.passes==0&&f.t.dct==null;
        assert f.t.relayLabel(f.now).equals("Check Park");
        int count=f.cmds.size();f.tick(0);assert f.cmds.size()==count;
        f.tick(0);f.tick(0);f.tick(0);
        assert f.check.disabled&&f.t.dct==null&&f.t.relayLabel(f.now).equals("Engine only");
        assert Collections.frequency(f.cmds,Dct.READ)==3;
        f=new DctCheck.Fake();f.payload=FIRST;f.tick(0);f.tick(0);f.tick(3);
        assert f.check.disabled&&f.t.dct==null&&Collections.frequency(f.cmds,Dct.READ)==2;
        f=new DctCheck.Fake();f.payload=FIRST;f.check.poll();
        assert !f.check.disabled&&f.cmds.isEmpty();
        f.tick(0,1100);
        assert f.check.disabled&&f.t.dct==null;
        f=new DctCheck.Fake();f.payload=shaftMoving;f.tick(0);f.payload=DctCheck.parked;
        f.tick(0);f.tick(0);f.tick(0);assert f.t.dct==null&&f.check.passes==2;
        f.tick(0);assert f.check.passes==3&&f.t.relayLabel(f.now).equals("Phone DCT");
        assert f.t.relayLabel(f.now+2000).equals("TCM stale");
        assert FactoryValues.decode(1,65526)==-1&&FactoryValues.decode(0,-1)==null;
        assert FactoryValues.decode(5,2)==null&&FactoryValues.decode(3,255)==null&&FactoryValues.decode(2,Double.NaN)==null;
        Telemetry t=new Telemetry();boolean[] supports=new boolean[256];Arrays.fill(supports,true);t.configure(supports,"");
        t.put(11,3.0,500);t.put(13,18.,500);t.put(52,null,500);
        assert t.fuelState(52,600).contains("low MAP")&&t.get(52,600)==null;
        assert !t.fuelState(52,1600).contains("low MAP");
        t.put(52,0.6655,601);assert t.fuelState(52,605).contains("Review")&&t.get(52,605)==0.6655;
        assert Panel.sources(t,605,false).contains("MAP");
        testExport();
        System.out.println("PASS 0.5.13 recorded stationary TCM startup, conflicting shaft rejection, moving rejection, live gear and expiry, factory bounds, AFR states, linked export");
    }
    private static void testExport()throws Exception{
        File root=Files.createTempDirectory("gt511").toFile();
        String id=UUID.randomUUID().toString();Map<String,File> files=new TreeMap<>();
        for(int i=0;i<2;i++){
            String diag="Forte-OBD-"+i+".csv",part="Forte-Performance-"+i+".csv";
            String row="\"date\",1,\"drive\",\"\",\""+id+"\",\"GT/6\",\"\"\n\"date\",2,\"segment\",\""+id+"\",\""+part+"\",\"performance\",\"\"\n";
            File file=UsbCsvExport.copy(root,diag,out->out.write(row.getBytes(StandardCharsets.UTF_8)));
            assert file.equals(UsbCsvExport.copy(root,diag,out->out.write(row.substring(0,18).getBytes(StandardCharsets.UTF_8))));
            files.put(diag,file);
            String header="kind,utc,elapsed_ms,session,graph_channels_mask,gear_source,a4_raw_hex,end_reason,samples_written,samples_dropped,sample_interval_ms"+PerformanceLog.channelColumns();
            String data=header+"\nstart"+PerformanceLog.emptyColumns()+"\n";
            files.put(part,UsbCsvExport.copy(root,part,out->out.write(data.getBytes(StandardCharsets.UTF_8))));
        }
        assert DriveIndex.write(root,files)==1&&DriveIndex.write(root,files)==1;
        List<String> merged=Files.readAllLines(new File(root,"GT-Drive-"+id+".csv").toPath());
        assert merged.size()==3&&root.list().length==5&&merged.get(1).contains("Forte-Performance-0")&&merged.get(2).contains("Forte-Performance-1");
        assert merged.get(0).split(",",-1).length==merged.get(1).split(",",-1).length;
        for(File f:files.values())Files.delete(f.toPath());
        Files.delete(new File(root,"GT-Drive-"+id+".csv").toPath());Files.delete(root.toPath());
    }
}
