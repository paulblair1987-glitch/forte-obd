package com.fortegt.obd;
import java.nio.file.*;
import java.io.*;
import java.util.*;

/** Replay ordered link delays against both real schedulers. Responses are synthetic. */
public class VirtualTiming {
    static void trial(String label,List<Integer> ms,int profile,boolean dct)throws Exception{
        RateCheck.Sim clock=new RateCheck.Sim(false,false);
        Telemetry t=new Telemetry();
        ScanLoop loop=new ScanLoop(clock,()->clock.now,clock::log,s->{},t,"sim");
        loop.select(profile);loop.prime(true);
        if(dct)loop.startDct(true);
        long warm=clock.now+12000;
        while(clock.now<warm){long wait=loop.step();clock.now+=wait;}
        clock.engine=ms.stream().mapToInt(Integer::intValue).toArray();
        clock.step=0;
        int[] ids={12,11,13,52,68,35,14};
        int[] before=Arrays.stream(ids).map(t::count).toArray();
        int prior=before[0],d=clock.dctRows;
        long start=clock.now,last=start;
        ArrayList<Long> gaps=new ArrayList<>();
        for(int n=0;clock.now-start<120000;n++){
            if(n>100000)throw new AssertionError("Stalled simulated clock");
            long wait=loop.step();clock.now+=wait;
            if(t.count(12)>prior){gaps.add(clock.now-last);last=clock.now;prior=t.count(12);}
        }
        if(gaps.isEmpty())throw new AssertionError("no RPM");
        Collections.sort(gaps);
        double sec=(clock.now-start)/1000.;
        StringBuilder row=new StringBuilder(label+","+ms.size()+","+Profiles.LABEL[profile]+","+dct);
        for(int i=0;i<ids.length;i++)row.append(String.format(Locale.US,",%.3f",(t.count(ids[i])-before[i])/sec));
        System.out.printf(Locale.US,"%s,%.3f,%d,%d%n",row,(clock.dctRows-d)/sec,gaps.get((int)Math.ceil(.95*gaps.size())-1),Math.max(clock.now-last,gaps.get(gaps.size()-1)));
    }
    static void run(String name,List<Integer> times)throws Exception{
        if(times.size()<100)return;
        for(int p:new int[]{Profiles.PERF,Profiles.TUNE,Profiles.FUEL})
            for(boolean dct:new boolean[]{false,true})trial(name,times,p,dct);
    }
    public static void main(String[] args)throws Exception{
        System.out.println("trace,delays,profile,dct,rpm,map,speed,measured,target,rail,timing,tcm,p95,max");
        String name="";List<Integer> ms=new ArrayList<>();
        try(BufferedReader in=Files.newBufferedReader(Paths.get(args[0],"events.tsv"))){
            for(String line;(line=in.readLine())!=null;){
                if(line.startsWith("B\t")){run(name,ms);name=line.substring(2);ms.clear();}
                else if(line.startsWith("R\t01")){
                    String[] r=line.split("\t",-1);
                    int delay=Integer.parseInt(r[3]);
                    if(!r[1].matches("01[02468A]0")&&delay>0)ms.add(delay);
                }
            }
        }
        run(name,ms);
    }
}
