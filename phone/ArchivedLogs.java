package com.fortegt.obd;

import java.io.*;
import java.util.*;
import java.util.zip.*;

/** Read-only export for existing pre-streaming phone logs. */
final class ArchivedLogs {
    private ArchivedLogs() {}

    static boolean available(File dir) { return files(dir).length > 0; }

    private static File[] files(File dir) {
        File[] saved=dir.listFiles((d,n)->new File(d,n).isFile() && n.matches("Relay-[0-9]+-[a-f0-9]+\\.csv"));
        if(saved==null)return new File[0];
        Arrays.sort(saved,Comparator.comparingLong(File::lastModified).reversed());
        return saved;
    }
    static void zip(File dir,OutputStream out)throws IOException {
        File[] logs=files(dir);
        if(logs.length==0)throw new IOException("No phone logs yet");
        try(ZipOutputStream z=new ZipOutputStream(out)){
            byte[] buf=new byte[16384];
            for(File f:logs){
                z.putNextEntry(new ZipEntry(f.getName()));
                try(InputStream in=new FileInputStream(f)){
                    int n;
                    while((n=in.read(buf))!=-1)z.write(buf,0,n);
                }
                z.closeEntry();
            }
        }
    }
}
