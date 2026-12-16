package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.ByteArrayInputStream;
import java.io.InputStream;
import java.io.File;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;

/** Desktop only. All writes go to a ByteArrayOutputStream. No hardware access. */
public final class SessionCheck implements SerialSession.Listener {
    private String end;
    private final List<String> stages = new ArrayList<>();
    public void status(String msg) { stages.add(msg); }
    public void ended(String msg) { end = msg; }

    // A stalled mock read finishes only when the session watchdog closes it.
    private static final class Silent extends InputStream {
        private boolean closed;
        public synchronized int read() {
            long limit = System.nanoTime() + 6000000000L;
            while (!closed && System.nanoTime() < limit) {
                try { wait(100); }
                catch (InterruptedException e) { throw new AssertionError(e); }
            }
            if (!closed) throw new AssertionError("Watchdog failed to close mock stream");
            return -1;
        }
        public synchronized void close() { closed = true; notifyAll(); }
    }

    private static Telemetry run(String name, boolean refuse, String replies,
            String expected, String error, boolean live) throws Exception {
        BluetoothDevice device = new BluetoothDevice();
        BluetoothSocket socket = device.socket = new BluetoothSocket();
        socket.fail = refuse;
        socket.in = replies == null ? new Silent()
                : new ByteArrayInputStream(replies.getBytes(StandardCharsets.US_ASCII));
        SessionCheck check = new SessionCheck();
        Telemetry t = new Telemetry();
        device.bond = BluetoothDevice.BOND_BONDED;
        File dir = Files.createTempDirectory("forte-session").toFile();
        CsvLog csvLog = new CsvLog(dir);
        BluetoothAttempt a = new BluetoothAttempt(device, csvLog);
        a.begin(false);
        a.handoff();
        new SerialSession(a, t, check).run();
        assert a.outcome().equals(check.end);
        ByteArrayOutputStream saved = new ByteArrayOutputStream();
        csvLog.copyTo(saved);
        String csv = saved.toString("UTF-8");
        assert csv.contains("initial_bond") && csv.contains("final_stage") && csv.contains("outcome");
        assert csv.contains(check.end);
        if (name.equals("missing prompt at EOF")) assert csv.contains("ATE0 read EOFException bytes=3");
        if (name.equals("Forte capture")) assert csv.contains("010C read EOFException bytes=0") && csv.contains("valid_samples\",\"10");
        assert csv.indexOf("initial_bond") < csv.indexOf("OPENING SERIAL");
        assert csv.contains("SPP socket open") == !refuse;
        assert csv.contains("ELM setup complete") == (live || name.equals("no ECU"));
        assert csv.contains("Primary PID received") == live;
        assert csvLog.file().delete() && dir.delete();
        assert a.summary().contains("Last success: " + (refuse ? "Android bonded" :
                live ? "Primary PID received" : name.equals("no ECU") ? "ELM setup complete" : "SPP socket open"));
        String sent = socket.out.toString("US-ASCII");
        assert sent.equals(expected) : "Unexpected output " + sent;
        assert check.end != null && check.end.startsWith(error) : check.end;
        assert check.stages.contains("LIVE | OBDLink LX") == live : check.stages;
        System.out.println("PASS " + name + " " + check.stages + " => " + check.end);
        return t;
    }

    public static void main(String[] args) throws Exception {
        if (!SessionCheck.class.desiredAssertionStatus()) throw new AssertionError("Run with -ea");
        String at = "ATE0\rATL0\rATS0\rATH0\rATSP0\r";
        String ok = "OK\r>OK\r>OK\r>OK\r>OK\r>";
        run("socket refused", true, "", "", "Bluetooth serial failed", false);
        run("ELM rejection", false, "?\r>", "ATE0\r", "Adapter rejected ATE0", false);
        run("missing prompt at EOF", false, "OK\r", "ATE0\r", "Adapter link ended during ATE0", false);
        run("silent adapter", false, null, "ATE0\r", "Adapter timeout: ATE0 (2500 ms)", false);
        run("no ECU", false, ok + "NO DATA\r>", at + "0100\r", "No OBD-II response", false);
        // End the finite script on the next RPM read. EOF here is deliberate.
        Telemetry rpm = run("RPM only then EOF", false, ok + "410000100000\r>410C0C80\r>",
                at + "0100\r010C\r010C\r", "Adapter link ended during 010C", true);
        assert rpm.count(12) == 1 && !rpm.supports(51) && rpm.boost(SystemClock.elapsedRealtime()) == null;
        Telemetry t = run("four channels then EOF", false,
                ok + "41 00 00 38 00 01\r>412000002000\r>410C0C80\r>410D00\r>410B23\r>413364\r>",
                at + "0100\r0120\r010C\r010D\r010B\r0133\r010C\r", "Adapter link ended during 010C", true);
        long now = SystemClock.elapsedRealtime();
        assert t.get(12,now) == 800 && t.get(13,now) == 0;
        assert Math.abs(t.get(11,now) - 35 * Obd.PSI_PER_KPA) < 0.0001;
        assert Math.abs(t.get(51,now) - 100 * Obd.PSI_PER_KPA) < 0.0001;
        assert Math.abs(t.boost(now) + 65 * Obd.PSI_PER_KPA) < 0.0001;
        assert t.freshInputs(now).equals("4/4  RPM  Speed  MAP  BARO");
        assert t.freshInputs(now + 1501).equals("1/4  BARO");
        assert t.freshInputs(now + 12500).equals("0/4");
        assert t.boost(now + 1501) == null;
        System.out.println("Validated synthetic values: 800 rpm, 0 mph, MAP 35 kPa, BARO 100 kPa.");
        // Replay actual December 15 ECU payloads. EOF is synthetic, not a diagnosis.
        Telemetry captured = run("Forte capture", false,
                "ATE0\rOK\r\r>OK\r\r>OK\r\r>OK\r\r>OK\r\r>SEARCHING...\r4100BE3EA813\r410080000011\r\r>"
                + "412000018000\r4120A007F011\r\r>4140FED08C01\r\r>416060000001\r\r>41800004000D\r\r>41A004000000\r\r>"
                + "410C0000\r\r>410D00\r\r>410B63\r\r>413363\r\r>410549\r\r>410F3F\r\r>411129\r\r>410E80\r\r>41627D\r\r>4163015E\r\r>",
                at + "0100\r0120\r0140\r0160\r0180\r01A0\r010C\r010D\r010B\r0133\r0105\r010F\r0111\r010E\r0162\r0163\r010C\r",
                "Adapter link ended during 010C",true);
        assert captured.count(12)==1 && captured.count(51)==1 && !captured.supports(0xA4);
        BluetoothDevice device = new BluetoothDevice();
        BluetoothSocket socket = device.socket = new BluetoothSocket();
        socket.in = new ByteArrayInputStream(new byte[0]);
        BluetoothAttempt attempt = new BluetoothAttempt(device,null);
        attempt.begin(BluetoothAttempt.Method.SOCKET);
        attempt.handoff();
        SessionCheck check = new SessionCheck();
        new SerialSession(attempt,new Telemetry(),check).run();
        assert check.end.startsWith("SECURE RFCOMM PASSED") && socket.out.size() == 0 && device.calls == 0;
        System.out.println("PASS secure RFCOMM test opens SPP without explicit bonding or OBD bytes");
        System.out.println("All nine session scenarios passed. No hardware was used.");
    }
}
