package com.fortegt.obd;

import java.io.IOException;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Queue;

public final class ObdTest {
    public static void main(String[] args) throws IOException {
        assert Arrays.equals(Obd.payload("010C\rSEARCHING...\r41 0C 0A B0\r>", 0x0C, 2),
                new byte[] {0x0A, (byte) 0xB0});
        assert Arrays.equals(Obd.payload("SEARCHING...410C4BE0", 0x0C, 2),
                new byte[] {0x4B, (byte) 0xE0});
        assert Obd.payload("NO DATA\r7F0112\r410C1\r410D25\r>", 0x0C, 2) == null;
        assert Obd.payload("7E803410D20\r>", 0x0D, 1) == null;

        Fixture fixture = new Fixture();
        fixture.discovery("4100 00 38 00 01", "4120 00 00 20 00");
        fixture.expect("010C", "41 0C 0A B0");
        fixture.expect("010D", "410D32");
        fixture.expect("010B", "410BC8");
        fixture.expect("0133", "413362");
        fixture.expect("010C", "410C4BE0");
        fixture.expect("010C", "NO DATA");
        Obd obd = new Obd(fixture);
        near(obd.read(0x0C), 684);
        near(obd.read(0x0D), 31.06856);
        double manifold = obd.read(0x0B);
        double baro = obd.read(0x33);
        near(manifold - baro, 14.79385);
        near(obd.read(0x0C), 4856);
        assert obd.read(0x0C) == null;
        assert fixture.requests.isEmpty();

        Fixture limited = new Fixture();
        limited.discovery("4100 00 10 00 00", null);
        limited.expect("010C", "410C0000");
        Obd limitedObd = new Obd(limited);
        near(limitedObd.read(0x0C), 0);
        assert limitedObd.read(0x33) == null;
        assert limitedObd.read(0x0B) == null;
        assert limited.requests.isEmpty();

        Fixture noEcu = new Fixture();
        noEcu.discovery("UNABLE TO CONNECT", null);
        try {
            new Obd(noEcu);
            throw new AssertionError("Expected an ECU connection error");
        } catch (IOException expected) {
            assert expected.getMessage().contains("No OBD-II response");
        }
        System.out.println("OBD tests passed");
    }

    private static void near(Double actual, double expected) {
        assert actual != null && Math.abs(actual - expected) < 0.001 : actual + " vs " + expected;
    }

    private static final class Fixture implements Obd.Adapter {
        final Queue<String[]> requests = new ArrayDeque<>();

        void expect(String command, String response) {
            requests.add(new String[] {command, response});
        }

        void discovery(String first, String second) {
            for (String command : new String[] {"ATE0", "ATL0", "ATS0", "ATH0", "ATSP0"}) {
                expect(command, "OK");
            }
            expect("0100", first);
            if (second != null) {
                expect("0120", second);
            }
        }

        @Override
        public String exchange(String command, int timeout) {
            String[] next = requests.remove();
            assert next[0].equals(command) : "Unexpected OBD request " + command;
            return next[1];
        }
    }
}
