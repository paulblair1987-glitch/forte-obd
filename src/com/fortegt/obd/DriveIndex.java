package com.fortegt.obd;

import java.io.*;
import java.util.*;
import java.nio.charset.StandardCharsets;

/** Build a logical drive from the copied snapshots, preserving gaps and original files. */
final class DriveIndex {
    private static final class Group {
        final Set<String> segments=new TreeSet<>(), traces=new TreeSet<>();
    }
    private static String quoted(String s){return CsvLog.quote(s);}
    private static BufferedReader open(File file)throws IOException{
        return new BufferedReader(new InputStreamReader(new FileInputStream(file),StandardCharsets.UTF_8));
    }
    private static void line(OutputStream out,String text)throws IOException{
        out.write((text+"\n").getBytes(StandardCharsets.UTF_8));
    }
    static int write(File folder,Map<String,File> copied)throws IOException{
        return write(folder,copied,true);
    }
    static int write(File folder,Map<String,File> copied,boolean diagnosticsOnly)throws IOException{
        return write(folder,copied,diagnosticsOnly,null);
    }
    static int write(File folder,Map<String,File> copied,boolean diagnosticsOnly,UsbCsvExport.Receipt receipt)throws IOException{
        int written=0;
        Map<String,Group> groups=new TreeMap<>();
        for(Map.Entry<String,File> entry:copied.entrySet()){
            if(!entry.getKey().startsWith("Forte-OBD-"))continue;
            Group group=null;String id=null;
            try(BufferedReader in=open(entry.getValue())){
                for(String row;(row=in.readLine())!=null;){
                    if(!row.contains(",\"drive\",")&&!row.contains(",\"segment\","))continue;
                    String[] f=row.split(",",7);
                    if(f.length!=7)continue;
                    if("\"drive\"".equals(f[2])&&f[4].matches("\"[a-f0-9-]{36}\"")){
                        id=f[4].substring(1,37);
                        group=groups.get(id);
                        if(group==null){group=new Group();groups.put(id,group);}
                        group.traces.add(entry.getValue().getName());
                    }else if(group!=null&&"\"segment\"".equals(f[2])&&quoted(id).equals(f[3])
                            &&f[4].matches("\"Forte-Performance-[a-zA-Z0-9.\\-]+\\.csv\"")){
                        String name=f[4].substring(1,f[4].length()-1);
                        if(copied.containsKey(name))group.segments.add(name);
                    }
                }
            }
        }
        for(Map.Entry<String,Group> item:groups.entrySet()){
            final Group g=item.getValue();
            if(!diagnosticsOnly&&g.segments.isEmpty())continue;
            String id=item.getKey();
            File index=UsbCsvExport.copy(folder,"GT-Drive-"+id+".csv",out->{
                line(out,"drive_id,segment_file,diagnostic_files,kind,utc,segment_elapsed_ms,session,graph_channels_mask,gear_source,a4_raw_hex,end_reason,samples_written,samples_dropped,sample_interval_ms"+PerformanceLog.channelColumns());
                StringBuilder traces=new StringBuilder();
                for(String name:g.traces){if(traces.length()>0)traces.append(';');traces.append(name);}
                if(g.segments.isEmpty()){
                    line(out,id+",,"+quoted(traces.toString())+",diagnostics_only"+PerformanceLog.emptyColumns());return;
                }
                for(String name:g.segments){
                    File part=copied.get(name);
                    String prefix=id+","+quoted(part.getName())+","+quoted(traces.toString())+",";
                    try(BufferedReader in=open(part)){
                        if(!PerformanceLog.matchesHeader(in.readLine()))throw new IOException("Unknown performance CSV format");
                        for(String row;(row=in.readLine())!=null;)line(out,prefix+row);
                    }
                }
            });
            written++;
            if(receipt!=null)receipt.linked(index);
        }
        return written;
    }
}
