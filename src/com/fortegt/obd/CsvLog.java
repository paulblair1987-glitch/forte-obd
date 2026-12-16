package com.fortegt.obd;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;
import java.util.TimeZone;
import java.util.UUID;

final class CsvLog implements Closeable {
    static final long MAX_BYTES=16*1024*1024;
    private final File file;
    private final BufferedCsv writer;
    CsvLog(File dir) throws IOException {
        file = new File(dir, "Forte-OBD-" + stamp(System.currentTimeMillis()).replace(':', '-')
                + "-" + UUID.randomUUID() + ".csv");
        writer = new BufferedCsv(file, "utc,elapsed_ms,event,pid_or_command,value,unit_or_state,raw_reply\n",
                MAX_BYTES, 0, null);
    }
    static String stamp(long ms){SimpleDateFormat f=new SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss.SSS'Z'",Locale.US);f.setTimeZone(TimeZone.getTimeZone("UTC"));return f.format(new Date(ms));}
    static String quote(String s){return "\""+s.replace("\r","\\r").replace("\n","\\n").replace("\"","\"\"")+"\"";}
    void row(long elapsed,String event,String pid,String value,String unit,String raw){
        if (writer.active()) writer.offer(quote(stamp(System.currentTimeMillis()))+","+elapsed+","+quote(event)+","+quote(pid)+","+quote(value)+","+quote(unit)+","+quote(raw)+"\n");
    }
    String error(){return writer.error().isEmpty() ? "complete".equals(writer.reason()) ? "" : writer.reason() : writer.error();}
    File file(){return file;}
    void copyTo(OutputStream out)throws IOException{// Export runs on the file executor. Drain the last rows of a closed attempt.
        if (!writer.active() && !writer.finished()) {
            try { writer.await(2500); }
            catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new IOException("Export interrupted", e); }
            if (!writer.finished()) throw new IOException("Still saving. Retry export.");
        }
        if (!writer.error().isEmpty()) throw new IOException(writer.error());
        writer.copyTo(out);}
    void await(long millis)throws InterruptedException{writer.await(millis);}
    @Override public void close()throws IOException{writer.stop("complete");}
}
