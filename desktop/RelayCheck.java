package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothSocket;
import java.io.*;
import java.nio.charset.StandardCharsets;

public final class RelayCheck {
    private static ByteArrayInputStream input(String data) {
        return new ByteArrayInputStream(data.getBytes(StandardCharsets.US_ASCII));
    }

    private static void rejected(String command) throws Exception {
        ByteArrayOutputStream writes = new ByteArrayOutputStream();
        try {
            new RelayProtocol().serve(input(command), new ByteArrayOutputStream(), input(""), writes);
            throw new AssertionError("Expected rejection");
        } catch (IOException expected) {
            assert writes.size() == 0;
        }
    }

    public static void main(String[] args) throws Exception {
        if (!RelayCheck.class.desiredAssertionStatus()) throw new AssertionError("Enable assertions");
        assert BluetoothFrame.readFrame(input("OK>"),'>',2).equals("OK");
        for(String bad:new String[]{"OK","XXX>"}){
            try{
                BluetoothFrame.readFrame(input(bad),'>',2);
                throw new AssertionError("Expected incomplete or oversized frame to fail");
            }catch(IOException expected){}
        }
        CallHold hold = new CallHold(0);
        assert hold.keep("unknown", 50);
        assert hold.keep(CallHold.KIA_CALL, 950) && hold.confirmed();
        assert hold.keep(CallHold.KIA_CALL, 900000);
        assert hold.keep("com.fortegt.obd/.DashboardActivity", 900300);
        assert !hold.keep("com.mnsoft.navi/.NaviApp", 902000);
        assert !new CallHold(0).keep("other/com.android.phone.InCallScreen", 2000);
        rejected("04\r");
        rejected("ATE0\n\r");
        rejected("01A4\r");
        rejected("ATE0XX\r");
        try {
            RelayProtocol.checkGreeting(input("NOPE\r"));
            throw new AssertionError("Wrong greeting accepted");
        } catch (IOException expected) { }

        String setup = "ATE0\rATL0\rATS0\rATH0\rATSP0\r";
        String replies = "OK\r>OK\r>OK\r>OK\r>OK\r>SEARCHING...\r410000100000\r>410C0C80\r>";
        ByteArrayOutputStream toRadio = new ByteArrayOutputStream();
        ByteArrayOutputStream toLx = new ByteArrayOutputStream();
        String permitted = setup + "0100\r010C\r";
        try {
            new RelayProtocol().serve(input(permitted + "01A4\r"), toRadio, input(replies), toLx);
            throw new AssertionError("Unadvertised PID accepted");
        } catch (IOException expected) {
            assert expected.getMessage().startsWith("Blocked");
        }
        assert toLx.toString("US-ASCII").equals(permitted);
        BluetoothDevice phone = new BluetoothDevice();
        phone.name = "Test phone";
        phone.expectedService = RelayProtocol.ID;
        BluetoothAttempt unpaired = new BluetoothAttempt(phone, null);
        unpaired.begin(BluetoothAttempt.Method.RELAY);
        assert unpaired.phase() == BluetoothAttempt.Phase.DONE && phone.calls == 0;
        phone.bond = BluetoothDevice.BOND_BONDED;
        phone.socket = new BluetoothSocket();
        phone.socket.in = new ByteArrayInputStream(toRadio.toByteArray());
        BluetoothAttempt paired = new BluetoothAttempt(phone, null);
        paired.begin(BluetoothAttempt.Method.RELAY);
        paired.handoff();
        Telemetry readings = new Telemetry();
        SessionCheck listener = new SessionCheck();
        new SerialSession(paired, readings, listener).run();
        assert readings.count(Telemetry.RPM) == 1;
        assert paired.outcome().equals("Adapter link ended during 010C");
        assert paired.lossHint().isEmpty();
        assert phone.socket.out.toString("US-ASCII").equals(permitted + "010C\r");
        System.out.println("PASS Kia call transitions, bonded relay, read-only filter, RPM and EOF");
    }
}
