package com.fortegt.obd;
import java.nio.file.*;
public final class MonitorReplay {
    public static void main(String[] args)throws Exception{
        int n=0;
        for(String line:Files.readAllLines(Paths.get(args[0]))){
            String r=line.replace('|','\r');
            assert Obd.payload(r,1,4)==null;
            Obd.Monitor m=Obd.monitor(r);
            assert m.status==0&&m.readiness.equals("MULTI");
            n++;
        }
        assert n==11;
        System.out.println("PASS all "+n+" saved 0101 responses, common MIL off and count zero, differing readiness retained as MULTI");
    }
}
