package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import android.os.SystemClock;
import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.Collections;

/** Optional real-time 60 s limit test using only desktop mocks. */
public final class ParkedLimitCheck implements SerialSession.Listener {
    private String outcome;
    public void status(String s) { }
    public void ended(String s) { outcome = s; }
    public static void main(String[] args) {
        if (!ParkedLimitCheck.class.desiredAssertionStatus()) throw new AssertionError("Use -ea");
        BluetoothDevice d = new BluetoothDevice();
        d.bond = BluetoothDevice.BOND_BONDED;
        d.socket = new BluetoothSocket();
        String stream = "OK\r>OK\r>OK\r>OK\r>OK\r>410000100000\r>"
                + String.join("", Collections.nCopies(10000, "410C0C80\r>"));
        d.socket.in = new ByteArrayInputStream(stream.getBytes(StandardCharsets.US_ASCII));
        BluetoothAttempt a = new BluetoothAttempt(d,null);
        a.armParked();
        a.begin(BluetoothAttempt.Method.PARKED);
        a.handoff();
        Telemetry data = new Telemetry();
        ParkedLimitCheck check = new ParkedLimitCheck();
        long start = SystemClock.elapsedRealtime();
        new SerialSession(a,data,check).run();
        long elapsed = SystemClock.elapsedRealtime()-start;
        assert a.phase() == BluetoothAttempt.Phase.DONE && !a.parkedActive();
        assert d.calls == 0 && data.count(12) > 100 && elapsed >= 59950 && elapsed < 63000;
        assert check.outcome.startsWith("Parked test time limit");
        System.out.println("PASS " + elapsed + " ms / synthetic " + check.outcome);
    }
}
