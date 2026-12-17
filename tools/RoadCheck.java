package com.fortegt.obd;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.zip.*;
public class RoadCheck {
    static void schedule(int[] lag, boolean legacy) {
        boolean[] ok=new boolean[256];
        for(int p:Obd.PIDS)ok[p]=p!=0xa4;
        PollPlan plan=new PollPlan(ok);
        long now=0;
        long[] last=new long[10];
        int[] gaps=new int[10], count=new int[10];
        for(int ms:lag){
            int i=plan.next(now);
            if(legacy){
                i=0;
                for(int j=1;j<10;j++)if(plan.due(j)<plan.due(i))i=j;
            }
            assert i>=0&&i<10;
            now=Math.max(now,plan.due(i))+ms;
            if(last[i]>0 && now-last[i]>Telemetry.ttl(Obd.PIDS[i]))gaps[i]++;
            count[i]++;
            last[i]=now;
            plan.complete(i,now);
        }
        for(int n:count)assert n>0;
        System.out.println((legacy?"0.4.8":"0.4.9")+" timing simulation, elapsed "+now+" ms. Counts "+Arrays.toString(count)+" stale gaps "+Arrays.toString(gaps));
    }
    public static void main(String[] args)throws Exception{
        if(!RoadCheck.class.desiredAssertionStatus())throw new Error();
        assert NeonLayout.quickLabel(false,false,false,false).equals("RELAY");
        assert NeonLayout.quickLabel(false,false,true,true).equals("RECORD");
        assert NeonLayout.quickLabel(false,true,false,true).equals("STOP REC");
        assert NeonLayout.quickLabel(true,false,false,false).equals("EXIT DEMO");
        assert NeonLayout.quickLabel(false,false,false,true).equals("WAIT");
        File dir=Files.createTempDirectory("fortePhoneTest").toFile();
        byte[] requests=Files.readAllBytes(Paths.get(args[0],"requests.bin"));
        byte[] replies=Files.readAllBytes(Paths.get(args[0],"replies.bin"));
        ByteArrayOutputStream radio=new ByteArrayOutputStream(),lx=new ByteArrayOutputStream();
        RelayJournal j=new RelayJournal(dir);
        try{
            new RelayProtocol().serve(new ByteArrayInputStream(requests),radio,new ByteArrayInputStream(replies),lx,
                (cmd,reply,start,end,fwd)->{
                    j.complete(cmd,reply,start,end,fwd);
                    try{Thread.sleep(1);}catch(Exception e){throw new RuntimeException(e);}
                });
        }catch(EOFException expected){}
        j.finish();j.await();
        assert !j.writing()&&j.error.isEmpty():j.error;
        assert Arrays.equals(requests,lx.toByteArray());
        RelayProtocol.checkGreeting(new ByteArrayInputStream(radio.toByteArray()));
        assert Arrays.equals(Arrays.copyOfRange(radio.toByteArray(),8,radio.size()),replies);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        RelayJournal.zip(dir,bytes);
        ZipInputStream z=new ZipInputStream(new ByteArrayInputStream(bytes.toByteArray()));
        assert z.getNextEntry()!=null;
        BufferedReader reader=new BufferedReader(new InputStreamReader(z,"UTF-8"));
        String line=reader.readLine();
        int lines=0,measurements=0;
        while((line=reader.readLine())!=null){
            String[] row=line.split(",",-1);
            assert row.length==9 && row[8].equals("0"):line;
            if(row[0].equals("reply"))lines++;
            if(!row[4].isEmpty())measurements++;
        }
        z.close();
        assert lines==2031 && measurements==2020 : lines+" "+measurements;
        System.out.println("PASS 2031 identical exchanges, 2020 decoded values, zero drops, phone ZIP and dashboard action states");
        for(File f:dir.listFiles())f.delete();
        dir.delete();
        int[] lag=Files.lines(Paths.get(args[0],"ms.txt")).mapToInt(Integer::parseInt).toArray();
        schedule(lag,true);
        schedule(lag,false);
    }
}
