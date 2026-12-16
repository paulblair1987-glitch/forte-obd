package com.fortegt.obd;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

final class UsbCsvExportTest {
    public static void main(String[] args) throws Exception {
        File root=Files.createTempDirectory("forte-usb-test").toFile();
        File marker=new File(root,"NEMESIS.data");
        File folder=new File(root,UsbCsvExport.ROOT_FOLDER);
        try {
            expectFailure(()->UsbCsvExport.findStick(root));
            Files.write(marker.toPath(),new byte[]{1});
            if(!UsbCsvExport.findStick(root).equals(root))throw new AssertionError("USB root mismatch");
            byte[] first="status,1\n".getBytes(StandardCharsets.UTF_8);
            File output=UsbCsvExport.copy(folder,"diag.csv",out->out.write(first));
            if(!output.equals(UsbCsvExport.copy(folder,"diag.csv",out->out.write(first))))
                throw new AssertionError("Retry duplicated the same export");
            byte[] updated="status,2\n".getBytes(StandardCharsets.UTF_8);
            File newer=UsbCsvExport.copy(folder,"diag.csv",out->out.write(updated));
            if(newer.equals(output)||!java.util.Arrays.equals(first,Files.readAllBytes(output.toPath()))
                    ||!java.util.Arrays.equals(updated,Files.readAllBytes(newer.toPath())))
                throw new AssertionError("Changed data failed to preserve the prior file");
            expectFailure(()->UsbCsvExport.copy(folder,"partial.csv",out->{out.write(first);throw new IOException("Test interruption");}));
            expectFailure(()->UsbCsvExport.copy(folder,"empty.csv",out->{}));
            expectFailure(()->UsbCsvExport.copy(folder,"../outside.csv",out->out.write(first)));
            if(folder.list().length!=2)throw new AssertionError("Empty or partial file remained");
            System.out.println("USB export passed: stick identification, CSV content, repeat copy, preservation and interrupted export");
        }finally{
            File[] files=folder.listFiles();
            if(files!=null)for(File file:files)Files.deleteIfExists(file.toPath());
            Files.deleteIfExists(folder.toPath());
            Files.deleteIfExists(marker.toPath());
            Files.deleteIfExists(root.toPath());
        }
    }

    private interface Check { void run() throws IOException; }
    private static void expectFailure(Check check)throws IOException{
        try{check.run();}catch(IOException expected){return;}
        throw new AssertionError("Expected export failure");
    }
}
