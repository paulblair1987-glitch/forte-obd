package com.fortegt.obd;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ArrayBlockingQueue;
import java.util.concurrent.TimeUnit;

/** Single producer-facing queue. Only the writer thread touches the output stream. */
final class BufferedCsv {
    private final ArrayBlockingQueue<String> queue = new ArrayBlockingQueue<>(256);
    private final File destination;
    private final long fileLimit;
    private final long storageLimit;
    private final String header;
    private final Footer footer;
    private final Thread worker;
    private volatile String reason = "";
    private volatile String error = "";
    private volatile long committed;
    private volatile int written;
    private volatile int dropped;
    private volatile boolean finished;

    interface Footer {
        String row(String reason, int written, int dropped);
    }

    BufferedCsv(File destination, String header, long fileLimit, long storageLimit, Footer footer) {
        this.destination = destination;
        this.header = header;
        this.fileLimit = fileLimit;
        this.storageLimit = storageLimit;
        this.footer = footer;
        worker = new Thread(this::write, "Forte CSV writer");
        worker.start();
    }

    synchronized boolean offer(String line) {
        if (!reason.isEmpty() || finished) return false;
        if (queue.offer(line)) return true;
        dropped++;
        stop("queue_overflow");
        return false;
    }

    synchronized void stop(String why) {
        if (reason.isEmpty()) reason = why;
    }

    int written() { return written; }
    int dropped() { return dropped; }
    boolean active() { return !finished && reason.isEmpty(); }
    boolean finished() { return finished; }
    String reason() { return reason; }
    String error() { return error; }

    void await(long millis) throws InterruptedException { worker.join(millis); }

    void copyTo(OutputStream out) throws IOException {
        long length = committed;
        if (length == 0) throw new IOException("No complete CSV data is available yet");
        try (FileInputStream in = new FileInputStream(destination)) {
            byte[] bytes = new byte[8192];
            while (length > 0) {
                int n = in.read(bytes, 0, (int)Math.min(bytes.length, length));
                if (n < 0) throw new EOFException("CSV changed during export");
                out.write(bytes, 0, n);
                length -= n;
            }
        }
    }

    private long available() throws IOException {
        File directory = destination.getParentFile();
        if (!directory.isDirectory() && !directory.mkdirs())
            throw new IOException("Cannot create log folder");
        long available = fileLimit;
        if (storageLimit > 0) {
            File[] previous = directory.listFiles();
            if (previous == null) throw new IOException("Cannot read session folder");
            long used = 0;
            for (File file : previous) if (file.isFile()) used += file.length();
            available = Math.min(available, storageLimit - used);
        }
        return available;
    }

    private void write() {
        long bytes = 0;
        try {
            long limit = available();
            int reserve = footer == null ? 0 : 512;
            byte[] start = header.getBytes(StandardCharsets.UTF_8);
            if (start.length + reserve >= limit) {
                synchronized (this) {
                    reason = "storage_limit";
                    dropped += queue.size();
                    queue.clear();
                }
                return;
            }
            if (!destination.createNewFile()) throw new IOException("Session file already exists");
            try (BufferedOutputStream out = new BufferedOutputStream(new FileOutputStream(destination))) {
                out.write(start);
                bytes = start.length;
                out.flush();
                committed = bytes;
                long lastFlush = System.nanoTime();
                while (reason.isEmpty() || !queue.isEmpty()) {
                    String item = queue.poll(200, TimeUnit.MILLISECONDS);
                    if (item != null) {
                        byte[] line = item.getBytes(StandardCharsets.UTF_8);
                        if (bytes + line.length + reserve > limit) {
                            synchronized (this) {
                                reason = "storage_limit";
                                dropped += queue.size() + 1;
                                queue.clear();
                            }
                            break;
                        }
                        out.write(line);
                        bytes += line.length;
                        written++;
                    }
                    if (bytes != committed && System.nanoTime() - lastFlush >= 500_000_000L) {
                        out.flush();
                        committed = bytes;
                        lastFlush = System.nanoTime();
                    }
                }
                if (footer != null) {
                    byte[] end = footer.row(reason, written, dropped).getBytes(StandardCharsets.UTF_8);
                    if (bytes + end.length > limit) throw new IOException("Session footer exceeds limit");
                    out.write(end);
                    bytes += end.length;
                }
                out.flush();
                committed = bytes;
            }
        } catch (IOException | InterruptedException exception) {
            synchronized (this) {
                error = exception.getMessage() == null ? "Writer interrupted" : exception.getMessage();
                reason = "write_error";
                dropped += queue.size();
                queue.clear();
            }
            if (exception instanceof InterruptedException) Thread.currentThread().interrupt();
        } finally {
            finished = true;
        }
    }
}
