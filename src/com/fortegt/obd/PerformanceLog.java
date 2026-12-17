package com.fortegt.obd;

import java.io.*;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Locale;
import java.util.UUID;

final class PerformanceLog {
    static final int INTERVAL = 200;
    static final int RPM = 0, SPEED = 1, BOOST = 4;
    static final int DEFAULT_CHANNELS = (1 << RPM) | (1 << SPEED) | (1 << BOOST);
    static final String[] KEYS = {"rpm","speed_mph","map_psi_abs","baro_psi_abs","boost_psi_rel",
            "coolant_f","intake_f","throttle_pct","timing_deg","torque_pct","reference_torque_nm",
            "a4_ratio","a4_status","gear","engine_hp_ecu_est","wheel_hp_road_est"};
    static final String[] LABELS = {"RPM","Speed","Manifold pressure","Barometric pressure","Boost / vacuum",
            "Coolant","Intake air","Throttle","Ignition timing","Actual torque","Reference torque",
            "A4 ratio","A4 status","Gear (0 P/N, 14 R)","Engine HP · ECU est.","Wheel HP · road est."};
    static final String[] UNITS = {"rpm","mph","psi abs","psi abs","psi rel","°F","°F","%","°","%","Nm",
            "ratio","code","gear","HP","HP"};
    private static final int[] PIDS = {Telemetry.RPM,Telemetry.SPEED,Telemetry.MAP,Telemetry.BARO,
            -1,Telemetry.COOL,Telemetry.IAT,Telemetry.THROTTLE,Telemetry.TIMING,Telemetry.TORQUE,
            Telemetry.REF,Telemetry.GEAR,-1,-1,-1,-1};
    private static final int FIXED_COLUMNS = 11;
    private static final String HEADER = header();
    private static final long PER_SESSION_LIMIT = 16L * 1024 * 1024;
    private final BufferedCsv writer;
    final File file;
    final String name;
    final long start;
    final int channels;
    final int interval;
    private long previous = Long.MIN_VALUE;
    private volatile long elapsed;
    private volatile long utc;

    PerformanceLog(File dir, String name, long start, long utc, int channels, int capMiB) {
        this(dir,name,start,utc,channels,capMiB,INTERVAL);
    }

    PerformanceLog(File dir, String name, long start, long utc, int channels, int capMiB, int interval) {
        this.name = name;
        this.start = start;
        this.utc = utc;
        this.channels = channels;
        this.interval = interval;
        file = new File(dir, "Forte-Performance-" + CsvLog.stamp(utc).replace(':', '-') + "-"
                + UUID.randomUUID().toString().substring(0, 8) + ".csv");
        String startRow = prefix("start", utc, 0, name, channels, "", "", "", "", "", Integer.toString(interval));
        writer = new BufferedCsv(file, HEADER + startRow + blanks() + "\n", PER_SESSION_LIMIT,
                capMiB * 1024L * 1024, (why, written, dropped) -> prefix("end", this.utc, elapsed,
                "", 0, "", "", why, Integer.toString(written), Integer.toString(dropped), "") + blanks() + "\n");
    }

    boolean record(Frame frame, long wallTime) {
        if (!writer.active() || frame.time < start ||
                (previous != Long.MIN_VALUE && frame.time - previous < interval)) return false;
        previous = frame.time;
        utc = wallTime;
        elapsed = frame.time - start;
        StringBuilder row = new StringBuilder(prefix("sample", wallTime, elapsed, "", 0,
                frame.gearSource, frame.a4Raw, "", "", "", ""));
        for (int i = 0; i < KEYS.length; i++) {
            row.append(',');
            if (!Double.isNaN(frame.values[i])) row.append(Double.toString(frame.values[i]));
            row.append(',');
            if (frame.ages[i] >= 0) row.append(frame.ages[i]);
        }
        return writer.offer(row.append('\n').toString());
    }

    void stop(String reason) { writer.stop(reason); }
    boolean active() { return writer.active(); }
    boolean finished() { return writer.finished(); }
    long elapsed() { return elapsed; }
    int count() { return writer.written(); }
    int dropped() { return writer.dropped(); }
    String reason() { return writer.reason(); }
    String error() { return writer.error(); }
    void await(long ms) throws InterruptedException { writer.await(ms); }

    static Frame capture(Telemetry data, long now) {
        double[] values = new double[KEYS.length];
        long[] ages = new long[KEYS.length];
        Arrays.fill(values, Double.NaN);
        Arrays.fill(ages, -1);
        synchronized (data) {
            for (int i = 0; i < PIDS.length; i++) {
                if (PIDS[i] >= 0) {
                    Double value = data.get(PIDS[i], now);
                    if (value != null) values[i] = value;
                    ages[i] = data.age(PIDS[i], now);
                }
            }
            Double boost = data.boost(now);
            Integer code = data.actualGear(now);
            Integer gear = data.gear(now);
            Dct.Sample observed=data.transmission(now);
            if(observed!=null)gear=observed.current;
            Double engine = data.engineHp(now);
            Double wheel = data.wheelHp(now);
            if (boost != null) {
                values[BOOST] = boost;
                ages[BOOST] = Math.max(ages[2], ages[3]);
            }
            if (code != null) {
                values[12] = code;
                ages[12] = data.statusAge(now);
            }
            if (gear != null) {
                values[13] = gear;
                ages[13] = Math.max(ages[RPM], ages[SPEED]);
                if ("TCM".equals(data.gearLabel()) || "ECU reported".equals(data.gearLabel()))
                    ages[13] = data.gearAge(now);
                else if (data.gearLabel().startsWith("ECU"))
                    ages[13] = Math.max(ages[13], Math.max(ages[11], ages[12]));
            }
            if (engine != null) {
                values[14] = engine;
                ages[14] = Math.max(ages[RPM], Math.max(ages[9], ages[10]));
            }
            if (wheel != null) {
                values[15] = wheel;
                ages[15] = ages[SPEED];
            }
            return new Frame(now, values, ages, data.gearLabel(), data.rawGear(now));
        }
    }

    static final class Frame {
        final long time;
        final double[] values;
        final long[] ages;
        final String gearSource;
        final String a4Raw;

        Frame(long time, double[] values, long[] ages, String gearSource, String a4Raw) {
            this.time = time;
            this.values = values;
            this.ages = ages;
            this.gearSource = gearSource;
            this.a4Raw = a4Raw;
        }
    }

    static final class History {
        final ArrayDeque<Frame> frames = new ArrayDeque<>();
        final Stats stats = new Stats();
        String name = "";
        String utc = "";
        int declared=-1;
        String saveState(){
            return count==0||declared!=count||state.isEmpty()||state.equals("interrupted")?"Incomplete":
                dropped>0?"Saved with "+dropped+" drops":"Saved";
        }
        String state = "interrupted";
        int channels = DEFAULT_CHANNELS;
        int count;
        int dropped;
        long duration;
    }

    static final class Stats {
        final int[] count = new int[KEYS.length];
        final double[] min = new double[KEYS.length];
        final double[] max = new double[KEYS.length];
        final double[] sum = new double[KEYS.length];

        void add(Frame frame) {
            for (int i = 0; i < KEYS.length; i++) {
                double value = frame.values[i];
                if (Double.isNaN(value) || Double.isInfinite(value)) continue;
                if (count[i]++ == 0) min[i] = max[i] = value;
                min[i] = Math.min(min[i], value);
                max[i] = Math.max(max[i], value);
                sum[i] += value;
            }
        }
    }

    static void append(ArrayDeque<Frame> frames, Frame frame) {
        if (frames.size() == 601) frames.removeFirst();
        frames.addLast(frame);
    }

    /** Reads a saved session with bounded memory, retaining at most 120 seconds around the selected end. */
    static History read(File source, long end, boolean summary) throws IOException {
        History result = new History();
        try (BufferedReader in = new BufferedReader(new InputStreamReader(
                new FileInputStream(source), StandardCharsets.UTF_8))) {
            if (!HEADER.trim().equals(in.readLine())) throw new IOException("Unrecognized session CSV header");
            String line;
            while ((line = in.readLine()) != null) {
                String[] cells = split(line);
                if (cells == null || cells.length != FIXED_COLUMNS + KEYS.length * 2) continue;
                try {
                    if ("start".equals(cells[0])) {
                        result.name = cells[3];
                        result.utc = cells[1];
                        result.channels = Integer.parseInt(cells[4]);
                    } else if ("end".equals(cells[0])) {
                        result.declared = Integer.parseInt(cells[8]);
                        result.dropped = Integer.parseInt(cells[9]);
                        result.state = cells[7];
                    } else if ("sample".equals(cells[0])) {
                        long time = Long.parseLong(cells[2]);
                        if (time < result.duration) continue;
                        result.duration = time;
                        result.count++;
                        if (summary || time <= end) {
                            double[] values = new double[KEYS.length];
                            long[] ages = new long[KEYS.length];
                            for (int i = 0; i < KEYS.length; i++) {
                                String v = cells[FIXED_COLUMNS + i * 2];
                                String age = cells[FIXED_COLUMNS + i * 2 + 1];
                                try { values[i] = v.isEmpty() ? Double.NaN : Double.parseDouble(v); }
                                catch (NumberFormatException ignored) { values[i] = Double.NaN; }
                                try { ages[i] = age.isEmpty() ? -1 : Long.parseLong(age); }
                                catch (NumberFormatException ignored) { ages[i] = -1; }
                            }
                            Frame frame = new Frame(time, values, ages, cells[5], cells[6]);
                            if (summary) result.stats.add(frame);
                            if (time <= end) append(result.frames, frame);
                        }
                    }
                } catch (NumberFormatException ignored) {
                    // An interrupted write may leave a malformed trailing row.
                }
            }
        }
        return result;
    }

    static boolean matchesHeader(String line){return HEADER.trim().equals(line);}
    static String channelColumns(){return HEADER.trim().substring(HEADER.indexOf(",rpm,"));}
    static String emptyColumns(){return ",,,,,,,,,,"+blanks();}
    private static String header() {
        StringBuilder out = new StringBuilder("kind,utc,elapsed_ms,session,graph_channels_mask,gear_source,a4_raw_hex,end_reason,samples_written,samples_dropped,sample_interval_ms");
        for (String key : KEYS) out.append(',').append(key).append(',').append(key).append("_age_ms");
        return out.append('\n').toString();
    }

    private static String blanks() {
        char[] blank = new char[KEYS.length * 2];
        Arrays.fill(blank, ',');
        return new String(blank);
    }

    private static String prefix(String kind, long utc, long elapsed, String name, int channels,
                                 String gear, String raw, String end, String count, String dropped, String interval) {
        return kind + "," + CsvLog.stamp(utc) + "," + elapsed + "," + CsvLog.quote(name) + ","
                + (channels == 0 ? "" : Integer.toString(channels)) + "," + gear + "," + raw + ","
                + end + "," + count + "," + dropped + "," + interval;
    }

    private static String[] split(String row) {
        String[] fields = new String[FIXED_COLUMNS + KEYS.length * 2];
        StringBuilder value = new StringBuilder();
        boolean quoted = false;
        int field = 0;
        for (int i = 0; i < row.length(); i++) {
            char c = row.charAt(i);
            if (c == '"') {
                if (quoted && i + 1 < row.length() && row.charAt(i + 1) == '"') {
                    value.append(c);
                    i++;
                } else quoted = !quoted;
            } else if (c == ',' && !quoted) {
                if (field >= fields.length - 1) return null;
                fields[field++] = value.toString();
                value.setLength(0);
            } else value.append(c);
        }
        if (quoted || field != fields.length - 1) return null;
        fields[field] = value.toString();
        return fields;
    }

    static String duration(long elapsed) {
        long seconds = Math.max(0, elapsed / 1000);
        return String.format(Locale.US, "%02d:%02d", seconds / 60, seconds % 60);
    }
}
