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

    static File findStick(File... roots) throws IOException {
        for (File root : roots) {
            if (root.isDirectory() && new File(root, "NEMESIS.data").isFile()) return root;
        }
        throw new IOException("USB not detected. Insert the Forte OBD update stick in the radio's USB data port.");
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
                target = new File(folder, name.substring(0, name.length() - 4) + "-copy-" + suffix + ".csv");
            }
            if (!temporary.renameTo(target)) throw new IOException("Could not finish saving " + name);
            return target;
        } finally {
            if (temporary.exists()) temporary.delete();
        }
    }

    private static boolean sameContent(File first, File other) throws IOException {
        if (!other.isFile() || first.length()!=other.length()) return false;
        try(FileInputStream a=new FileInputStream(first); FileInputStream b=new FileInputStream(other)) {
            byte[] left=new byte[8192];
            byte[] right=new byte[left.length];
            long leftToRead=first.length();
            while(leftToRead>0){
                int size=(int)Math.min(left.length,leftToRead);
                readBlock(a,left,size);
                readBlock(b,right,size);
                if(!Arrays.equals(left,right))return false;
                leftToRead-=size;
            }
            return a.read()==-1&&b.read()==-1;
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
