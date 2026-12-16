package com.fortegt.obd;

import java.io.*;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;

final class PerformanceLogTest {
    private static final long UTC = 1797262200000L;
    private static int assertions;

    private static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
        assertions++;
    }

    public static void main(String[] args) throws Exception {
        File dir = Files.createTempDirectory("forte-performance").toFile();
        Telemetry data = new Telemetry();
        boolean[] supported = new boolean[256];
        for (int pid : Obd.PIDS) supported[pid] = true;
        data.configure(supported, "test");
        data.put(Telemetry.SPEED, 0.0, 1000);
        data.put(Telemetry.RPM, 850.0, 1000);
        data.put(Telemetry.MAP, 8.0, 1000);
        data.put(Telemetry.BARO, 14.0, 1000);
        data.putGear(null, 0, "01000000", 1000);
        PerformanceLog.Frame first = PerformanceLog.capture(data, 1000);
        check(first.values[1] == 0 && first.ages[1] == 0, "valid zero with sample age");
        check(first.values[4] == -6, "signed relative pressure");
        check(first.values[12] == 0 && Double.isNaN(first.values[11]) && first.a4Raw.equals("01000000"), "independent A4 status and ratio");
        check(Double.isNaN(first.values[13]) && Double.isNaN(first.values[14]) && Double.isNaN(first.values[15]), "derived channels missing when unsupported");
        PerformanceLog.Frame stale = PerformanceLog.capture(data, 3300);
        check(Double.isNaN(stale.values[1]) && stale.ages[1] == 2300, "stale zero becomes blank, retains age");
        check(Double.isNaN(stale.values[4]) && stale.a4Raw.isEmpty(), "stale dependent values absent");
        PerformanceLog log = new PerformanceLog(dir, "Test, \"zero\"", 1000, UTC, PerformanceLog.DEFAULT_CHANNELS, 32);
        check(log.record(first, UTC), "first frame accepted");
        check(!log.record(PerformanceLog.capture(data, 1100), UTC + 100), "sample gate");
        check(log.record(stale, UTC + 2300), "stale snapshot accepted");
        log.stop("connection_ended");
        check(!log.record(first, UTC), "no samples after stop");
        log.await(5000);
        check(log.finished() && log.error().isEmpty() && log.count() == 2, "writer drained and finalized");
        PerformanceLog.History history = PerformanceLog.read(log.file, 0, true);
        check(history.count == 2 && history.frames.size() == 1 && history.duration == 2300, "history window and whole-session metadata");
        check(history.state.equals("connection_ended") && history.name.equals("Test, \"zero\""), "footer and CSV escaping");
        check(history.stats.count[1] == 1 && history.stats.max[1] == 0 && history.stats.count[15] == 0, "summary ignores blanks and keeps zero");
        File partial = new File(dir, "partial.csv");
        java.util.List<String> rows = Files.readAllLines(log.file.toPath());
        Files.write(partial.toPath(), rows.subList(0, rows.size() - 1));
        check(PerformanceLog.read(partial, Long.MAX_VALUE, false).state.equals("interrupted"), "interrupted file recoverable");
        File filler = new File(dir, "storage-fixture");
        try (RandomAccessFile space = new RandomAccessFile(filler, "rw")) { space.setLength(1024L * 1024); }
        PerformanceLog full = new PerformanceLog(dir, "No room", 1000, UTC, 1, 1);
        full.await(5000);
        check(full.finished() && full.reason().equals("storage_limit") && !full.file.exists(), "storage cap prevents creation");
        PerformanceLog slower = new PerformanceLog(dir,"Slower capture",1000,UTC,1,32,400);
        check(slower.record(first,UTC) && !slower.record(PerformanceLog.capture(data,1200),UTC+200)
                && slower.record(PerformanceLog.capture(data,1400),UTC+400), "configured 400 ms gate");
        slower.stop("app_left");
        slower.await(5000);
        check(slower.finished() && slower.count()==2 && slower.file.delete(), "400 ms writer finalized on app exit");
        for (int i = 0; i < 2250; i++) PerformanceLog.append(history.frames, first);
        check(history.frames.size() == 601, "bounded graph memory");

        if (args.length > 0) {
            PerformanceLog example = new PerformanceLog(dir, "Synthetic demo · no vehicle data", 0, UTC,
                    PerformanceLog.DEFAULT_CHANNELS, 32);
            for (PerformanceLog.Frame frame : LoggerLayout.demo(120000)) {
                while (example.active() && example.count() + 100 < frame.time / 200) Thread.sleep(2);
                if (!example.record(frame, UTC + frame.time)) throw new IOException("Synthetic sample not accepted");
            }
            example.stop("user_stop");
            example.await(5000);
            check(example.finished() && example.count() == 601, "complete synthetic sample");
            Files.move(example.file.toPath(), new File(args[0]).toPath(), StandardCopyOption.REPLACE_EXISTING);
        }
        check(filler.delete() && partial.delete() && log.file.delete() && dir.delete(), "temporary test files removed");
        System.out.println("PerformanceLogTest: " + assertions + " assertions passed");
    }
}
