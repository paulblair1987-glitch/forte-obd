package com.fortegt.obd;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/** Copies a CSV to the identified NEMESIS stick without publishing partial writes. */
final class UsbCsvExport {
    static final String ROOT_FOLDER = "Forte-OBD-Logs";

    interface Source {
        void write(OutputStream stream) throws IOException;
    }

    static File[] collect(File... folders)throws IOException{
        java.util.List<File> files=new java.util.ArrayList<>();
        for(File folder:folders){
            if(!folder.exists())continue;
            File[] found=folder.listFiles(f->f.isFile()&&f.getName().endsWith(".csv")&&f.length()>0);
            if(found==null)throw new IOException("Cannot list saved CSVs");
            Arrays.sort(found);
            files.addAll(Arrays.asList(found));
        }
        return files.toArray(new File[files.size()]);
    }

    static File findStick(File... roots) throws IOException {
        for (File root : roots) {
            if (root.isDirectory() && new File(root, "NEMESIS.data").isFile()) return root;
        }
        throw new IOException("USB not detected. Insert the GT Performance update stick in the radio's USB data port.");
    }

    static File copy(File folder, String name, Source source) throws IOException {
        if (!name.endsWith(".csv") || !name.equals(new File(name).getName()) || name.indexOf('\\') >= 0)
            throw new IOException("Invalid CSV filename");
        if (!folder.isDirectory() && !folder.mkdirs()) throw new IOException("Cannot create " + folder);
        File temporary = File.createTempFile("Forte-export-", ".partial", folder);
        try {
            try (FileOutputStream out = new FileOutputStream(temporary)) {
                source.write(out);
                out.getFD().sync();
            }
            if (temporary.length() == 0) throw new IOException("CSV is empty");
            File target = new File(folder, name);
            for (int suffix = 2; target.exists(); suffix++) {
                if (sameContent(temporary,target)) return target;
                // Reuse an already exported longer snapshot of the same unique diagnostic log.
                // Never overwrite the user's earlier snapshot on FAT.
                if(name.startsWith("Forte-OBD-")&&target.length()>temporary.length()&&prefixOf(temporary,target))return target;
                target = new File(folder, name.substring(0, name.length() - 4) + "-copy-" + suffix + ".csv");
            }
            if (!temporary.renameTo(target)) throw new IOException("Could not finish saving " + name);
            return target;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    static final class Receipt {
        private final File[] requested;
        private final java.util.Map<String,File> saved=new java.util.LinkedHashMap<>();
        private final java.util.List<File> linked=new java.util.ArrayList<>();
        void linked(File file){linked.add(file);}
        String error="";
        Receipt(File[] files){requested=files.clone();}
        void saved(File from,File to){saved.put(from.getName(),to);}
        int completed(){return saved.size();}
        boolean complete(){return error.isEmpty()&&completed()==requested.length;}
        java.util.Map<String,File> snapshots(){return saved;}
        private static String kind(String name){
            if(name.startsWith("Forte-Performance-"))return "performance";
            if(name.startsWith("Forte-OBD-"))return "diagnostic";
            return "other";
        }
        String summary(){
            int diagnostics=0,performance=0,other=0;
            for(String name:saved.keySet()){
                if("diagnostic".equals(kind(name)))diagnostics++;
                else if("performance".equals(kind(name)))performance++;
                else other++;
            }
            return completed()+" of "+requested.length+" original CSVs on USB\n"+
                "Performance: "+performance+" · Diagnostics: "+diagnostics+
                " · Other: "+other+" · Linked sessions: "+linked.size();
        }
        File write(File folder)throws IOException{
            String name="GT-Export-"+java.util.UUID.randomUUID()+".csv";
            return copy(folder,name,out->{
                StringBuilder csv=new StringBuilder("category,requested_file,usb_file,status,detail\n");
                for(File request:requested){
                    String original=request.getName();File actual=saved.get(original);
                    csv.append(kind(original)).append(',').append(CsvLog.quote(original)).append(',')
                       .append(CsvLog.quote(actual==null?"":actual.getName())).append(',')
                       .append(actual==null?"not_saved":"available").append(",\n");
                }
                for(File index:linked)csv.append("linked_session,,").append(CsvLog.quote(index.getName())).append(",available,\n");
                csv.append("summary,,,").append(complete()?"complete":"incomplete").append(',')
                   .append(CsvLog.quote(summary().replace('\n',' ')+(error.isEmpty()?"":" · "+error.replace('\n',' ').replace('\r',' ')))).append('\n');
                out.write(csv.toString().getBytes(java.nio.charset.StandardCharsets.UTF_8));
            });
        }
    }

    private static boolean sameContent(File first, File other) throws IOException {
        if (!other.isFile() || first.length()!=other.length()) return false;
        return prefixOf(first,other);
    }
    private static boolean prefixOf(File first,File other)throws IOException{
        try(FileInputStream a=new FileInputStream(first); FileInputStream b=new FileInputStream(other)) {
            byte[] left=new byte[8192];
            byte[] right=new byte[left.length];
            long leftToRead=first.length();
            while(leftToRead>0){
                int size=(int)Math.min(left.length,leftToRead);
                readBlock(a,left,size);
                readBlock(b,right,size);
                for(int i=0;i<size;i++)if(left[i]!=right[i])return false;
                leftToRead-=size;
            }
            return a.read()==-1;
        }
    }

    private static void readBlock(FileInputStream stream,byte[] buffer,int size)throws IOException{
        for(int offset=0;offset<size;){
            int n=stream.read(buffer,offset,size-offset);
            if(n<0)throw new IOException("CSV changed during copy");
            offset+=n;
        }
    }
}
