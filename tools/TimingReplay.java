package com.fortegt.obd;
import java.io.*;
import java.nio.file.*;
import java.util.*;
/** Simulated response bodies, recorded sequence of response durations. */
public final class TimingReplay {
    static long now=10000;
    static int[] ms;
    static int n;
    static boolean reject;
    static String reply(String cmd,int timeout){
        now+=ms[n++%ms.length];
        if(cmd.equals("014423"))return reject?"NO DATA":"41448000230189";
        if(cmd.equals("010D110E"))return reject?"NO DATA":"410D0011200E80";
        if(cmd.equals("01060745"))return "41068007804580";
        if(Profiles.command(cmd)){
            int p=Integer.parseInt(cmd.substring(2),16);
            return cmd.equals("0123")?"41230189":"41"+cmd.substring(2)+"80008000".substring(0,2*Profiles.length(p));
        }
        return AlphaCheck.reply(cmd,timeout);
    }
    static void simulate(boolean fallback)throws Exception{
        n=0;reject=fallback;now=10000;
        ScanLoop l=new ScanLoop(TimingReplay::reply,()->now,(k,v)->{},s->{},new Telemetry(),"bench");
        l.select(Profiles.TUNE);l.prime(true);
        while(n<ms.length*4){long pause=l.step();now+=pause;}
        System.out.print(fallback?"New groups rejected":"New groups accepted");
        for(int p:new int[]{12,13,11,14,52,68,35,6,7,69})System.out.printf(Locale.US,"  %02X=%.2f",p,l.data.hz(p));
        System.out.println();
    }
    public static void main(String[] args)throws Exception{
        ms=Files.lines(Paths.get(args[0])).mapToInt(Integer::parseInt).toArray();
        simulate(false);simulate(true);
        if(args.length==1)return;
        Telemetry a=new Telemetry(),b=new Telemetry();
        boolean[] ok=new boolean[256];ok[11]=ok[12]=ok[13]=true;
        a.configure(ok,"");b.configure(ok,"");
        DriveStream tx=new DriveStream("test",a),rx=new DriveStream("test",b);
        List<String> result=new ArrayList<>();
        for(String line:Files.readAllLines(Paths.get(args[1]))){
            String[] row=line.split(" ");
            long t=Long.parseLong(row[0]),age=Long.parseLong(row[2]);
            int p=Integer.parseInt(row[1]);
            tx.publish(p,Double.parseDouble(row[3]),t,null,"");
            DriveStream.Frame f=new DriveStream.Frame(AlphaCheck.input(tx.snapshot(t,1)),1);
            rx.apply(f,t,age,(e,d)->result.add(e.equals("timing_hold")?"held":d.contains(";NA;")?"NA":"ok"));
        }
        System.out.printf("Core observations %d  fresh %d  held %d  unavailable %d%n",result.size(),Collections.frequency(result,"ok"),Collections.frequency(result,"held"),Collections.frequency(result,"NA"));
    }
}
