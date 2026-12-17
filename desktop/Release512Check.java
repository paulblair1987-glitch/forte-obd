package com.fortegt.obd;

import java.io.File;
import java.lang.reflect.Method;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

public final class Release512Check {
    public static void main(String[] args)throws Exception{
        final long[] clock={10000}, delay={15};
        final String[] response={null};
        List<String> events=new ArrayList<>(), commands=new ArrayList<>();
        Obd.Adapter adapter=(command, timeout)->{
            clock[0]+=delay[0];commands.add(command);
            if(response[0]!=null)return response[0];
            if(command.startsWith("AT"))return command.equals("ATDPN")?"A6":"OK";
            if(command.equals(Dct.READ))return DctCheck.parked;
            if(command.equals(ScanLoop.BUNDLE))return RateCheck.five;
            return Preview2Check.fixture(command,timeout);
        };
        Telemetry data=new Telemetry();
        ScanLoop loop=new ScanLoop(adapter,()->clock[0],(e,d)->events.add(e+";"+d),m->{},data,"release512");
        loop.prime(true);
        loop.startDct(true);
        assert loop.transmission.passes==1;
        for(int i=0;i<3;i++){clock[0]+=650;loop.step();}
        assert !commands.contains(Dct.SHORT):commands;
        Method latency=ScanLoop.class.getDeclaredMethod("primaryLatency",int.class,boolean.class,long.class);
        latency.setAccessible(true);
        assert (Boolean)latency.invoke(loop,0,false,513L);
        assert !(Boolean)latency.invoke(loop,0,false,513L);
        assert (Boolean)latency.invoke(loop,0,false,180L);
        assert (Boolean)latency.invoke(loop,0,false,513L);
        assert !(Boolean)latency.invoke(loop,1,true,513L);
        assert !(Boolean)latency.invoke(loop,2,true,156L);
        assert !(Boolean)latency.invoke(loop,1,false,651L);
        Method decode=ScanLoop.class.getDeclaredMethod("decode",int.class,String.class,boolean.class,String[].class);
        decode.setAccessible(true);
        String[] reason=new String[2];
        Double[] values=(Double[])decode.invoke(null,3,"4144FFFF230180",true,reason);
        assert values[0]==null&&values[1]>0&&"endpoint_FFFF".equals(reason[0]);
        values=(Double[])decode.invoke(null,3,"41440000230180",true,reason);
        assert values[0]==null&&values[1]>0&&"endpoint_0000".equals(reason[0]);
        assert decode.invoke(null,3,"4144FFFF230180\n4144FFFF230181",true,reason)==null;
        assert decode.invoke(null,3,"4144FFFF230180",false,reason)==null;
        File folder=Files.createTempDirectory("gt512-receipt-").toFile();
        try{
            File diag=new File("Forte-OBD-test.csv"),perf=new File("Forte-Performance-test.csv");
            UsbCsvExport.Receipt receipt=new UsbCsvExport.Receipt(new File[]{diag,perf});
            File saved=UsbCsvExport.copy(folder,diag.getName(),out->out.write(
                "UTC,0,\"drive\",\"\",\"11111111-1111-1111-1111-111111111111\",\"\",\"\"\n".getBytes(StandardCharsets.UTF_8)));
            receipt.saved(diag,saved);
            assert DriveIndex.write(folder,receipt.snapshots(),false,receipt)==0;
            receipt.error="USB disconnected";
            String csv=new String(Files.readAllBytes(receipt.write(folder).toPath()),StandardCharsets.UTF_8);
            assert csv.contains("diagnostic,\"Forte-OBD-test.csv\",\"Forte-OBD-test.csv\",available,");
            assert csv.contains("performance,\"Forte-Performance-test.csv\",\"\",not_saved,");
            assert csv.contains("summary,,,incomplete,")&&csv.contains("USB disconnected");
        }finally{
            for(File f:folder.listFiles())Files.deleteIfExists(f.toPath());
            Files.delete(folder.toPath());
        }
        System.out.println("PASS 0.5.12 bounded late reply, classic TCM start, AFR endpoints and interrupted export receipt");
    }
}


