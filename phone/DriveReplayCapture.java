package com.fortegt.obd;

import java.io.IOException;
import java.io.Writer;
import java.nio.charset.StandardCharsets;

/** In-memory CSV for a saved phone drive, with a bound before WebView loading. */
final class DriveReplayCapture extends Writer {
    static final int LIMIT = 4 * 1024 * 1024;
    private final StringBuilder csv = new StringBuilder();

    @Override public void write(char[] slice, int offset, int length) throws IOException {
        if (length > LIMIT - csv.length()) throw new IOException("Saved drive is too large for this replay");
        csv.append(slice, offset, length);
    }

    @Override public void flush() {}
    @Override public void close() {}

    byte[] bytes() {
        return csv.toString().getBytes(StandardCharsets.US_ASCII);
    }
}

