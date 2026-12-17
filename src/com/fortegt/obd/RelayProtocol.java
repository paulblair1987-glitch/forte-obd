package com.fortegt.obd;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.util.UUID;

/** One bonded radio per session. The phone independently enforces the read-only query policy. */
final class RelayProtocol {
    static boolean returnAllowed(long now,long saved,String prior,String selected){
        return saved>=0&&now>=saved&&now-saved<=900000L&&prior!=null&&!prior.isEmpty()&&prior.equals(selected);
    }
    static final UUID ID = UUID.fromString("a3ef7ee0-4e0d-42d4-98b6-0e2093a5f028");
    private static final byte[] HELLO = "FORTE/1\r".getBytes(StandardCharsets.US_ASCII);
    private final String[] setup = Obd.setupCommands();
    private int step;
    private final byte[][] maps = new byte[8][];

    static void checkGreeting(InputStream input) throws IOException {
        for (byte expected : HELLO) {
            if (input.read() != expected) throw new IOException("Unexpected phone relay greeting");
        }
    }

    private boolean permits(String command) {
        if (step < setup.length) return setup[step].equals(command);
        if (!command.startsWith("01") || !Obd.allowed(command)) return false;
        int pid = Integer.parseInt(command.substring(2), 16);
        return pid == 0 || Obd.advertised(maps[(pid - 1) / 32], (pid - 1) % 32 + 1);
    }

    interface Trace {
        void complete(String command, String reply, long request, long received, long forwarded);
    }
    void serve(InputStream radio, OutputStream toRadio, InputStream lx, OutputStream toLx) throws IOException {
        serve(radio,toRadio,lx,toLx,null);
    }
    void serve(InputStream radio, OutputStream toRadio, InputStream lx, OutputStream toLx, Trace trace) throws IOException {
        toRadio.write(HELLO);
        toRadio.flush();
        while (true) {
            String command = BluetoothFrame.readFrame(radio, '\r', 5);
            if (!permits(command)) throw new IOException("Blocked unexpected radio command");
            long request=System.nanoTime();
            toLx.write((command + "\r").getBytes(StandardCharsets.US_ASCII));
            toLx.flush();
            String reply = BluetoothFrame.readFrame(lx, '>', 4095);
            long received=System.nanoTime();
            if (step < setup.length) {
                if (reply.contains("OK")) step++;
            } else {
                int pid = Integer.parseInt(command.substring(2), 16);
                if (pid % 32 == 0) maps[pid / 32] = Obd.parse(reply, pid, 4, true);
            }
            toRadio.write((reply + ">").getBytes(StandardCharsets.US_ASCII));
            toRadio.flush();
            if(trace!=null)trace.complete(command,reply,request,received,System.nanoTime());
        }
    }
}
