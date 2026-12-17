package com.fortegt.obd;

import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;

/** Bounded ASCII framing shared by LX reads and the older radio protocol. */
final class BluetoothFrame {
    private BluetoothFrame() {}

    static String readFrame(InputStream input, int end, int limit) throws IOException {
        StringBuilder result = new StringBuilder();
        while (true) {
            int c = input.read();
            if (c < 0) throw new EOFException("Bluetooth link ended");
            if (c == end) return result.toString();
            if (c > 127 || result.length() == limit) throw new IOException("Invalid Bluetooth frame");
            result.append((char)c);
        }
    }
}
