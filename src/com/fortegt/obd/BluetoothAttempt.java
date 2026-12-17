package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.os.ParcelUuid;
import android.os.Parcelable;
import android.os.SystemClock;
import java.io.IOException;
import java.util.LinkedHashSet;
import java.util.ArrayDeque;
import java.util.Locale;
import java.util.Set;
import java.util.UUID;

/** One adapter selection. Only the activity drives pairing and optional SDP.
 * Once handed to SerialSession the worker owns the log through shutdown. */
final class BluetoothAttempt {
    static final UUID SPP = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    static final String REASON = "android.bluetooth.device.extra.REASON";
    static final String PAIRING_VARIANT = "android.bluetooth.device.extra.PAIRING_VARIANT";
    static final int PAIR_MS = 30000, INSPECT_MS = 12000;
    enum Phase { NEW, PAIR, INSPECT, READY, SERIAL, WATCH, DONE }
    enum Method {
        EXPLICIT("A · Explicit pairing"), SOCKET("B · Secure RFCOMM"),
        BONDED("C · Already paired"), INSPECT("D · Inspect services"), SAVED("E · Last selected, no scan"),
        PARKED("F · Kia Device Connections test (parked)"),
        WATCH("G · Link watch (passive, parked)"),
        RELAY("Phone relay · Select your paired phone");

        boolean pairedOnly() { return this == RELAY || this == BONDED || this == PARKED || this == WATCH; }

        final String label;
        Method(String label) { this.label = label; }
    }
    final BluetoothDevice device;
    final CsvLog log;
    private final long started = SystemClock.elapsedRealtime();
    private Phase phase = Phase.NEW;
    private String label = "Adapter", type = "Unknown", bond = "Unknown", create = "Not called";
    private String services = "No UUID information", list = "";
    private String last = "Adapter selected", result = "";
    private final Set<UUID> seen = new LinkedHashSet<>();
    private final ArrayDeque<String> events = new ArrayDeque<>();
    private long pairingStarted = -1;
    private String lastReason = "No pairing result yet";
    private Method method;
    // 0.4.5: passive record of what Android reports for this adapter. Observation only.
    private final LinkWatch watch = new LinkWatch();
    private long watchArmed = -1, watchFrom = -1, watchUntil = -1, failAt = -1;
    private boolean failLocal, failOpening;
    private String condition = "", loss = "";

    BluetoothAttempt(BluetoothDevice d, CsvLog log) {
        device = d;
        this.log = log;
    }

    synchronized void row(String key, String value) {
        if (events.size() >= 24) events.removeFirst();
        events.addLast((SystemClock.elapsedRealtime() - started) + " ms  " + key + "  " + value);
        if (log != null) log.row(SystemClock.elapsedRealtime(), "bluetooth", key, value, "", "");
    }

    synchronized String recentEvents() {
        StringBuilder lines = new StringBuilder();
        for (String event : events) lines.append(event).append('\n');
        return lines.toString();
    }

    synchronized void observe(String key, String value) {
        if (phase != Phase.DONE) row(key, value);
    }

    synchronized void socketOpening() {
        if (method == Method.SOCKET) pairingStarted = SystemClock.elapsedRealtime();
        row("secure_rfcomm", serviceId().toString());
    }

    synchronized boolean relay() { return method == Method.RELAY; }
    volatile boolean stream;
    synchronized UUID serviceId() { return relay() ? (stream ? DriveStream.ID : RelayProtocol.ID) : SPP; }

    static String aospReason(int reason) {
        switch (reason) {
            case 0: return "Success";
            case 1: return "Authentication failed";
            case 2: return "Authentication rejected";
            case 3: return "Authentication canceled";
            case 4: return "Remote device down";
            case 5: return "Discovery in progress";
            case 6: return "Authentication timed out";
            case 7: return "Repeated attempts";
            case 8: return "Remote authentication canceled";
            case 9: return "Bond removed";
            default: return "Unmapped";
        }
    }

    static String bondName(int state) {
        switch (state) {
            case BluetoothDevice.BOND_NONE: return "NONE";
            case BluetoothDevice.BOND_BONDING: return "BONDING";
            case BluetoothDevice.BOND_BONDED: return "BONDED";
            default: return "Unknown";
        }
    }

    static String typeName(int type) {
        switch (type) {
            case BluetoothDevice.DEVICE_TYPE_CLASSIC: return "Classic";
            case BluetoothDevice.DEVICE_TYPE_LE: return "LE";
            case BluetoothDevice.DEVICE_TYPE_DUAL: return "Dual";
            default: return "Unknown";
        }
    }

    // Keep device serial numbers, arbitrary device names and MACs out of diagnostic fields.
    static String family(BluetoothDevice device) {
        String name;
        try { name = device.getName(); }
        catch (RuntimeException e) { return "Unknown adapter"; }
        String n = name == null ? "" : name.toUpperCase(Locale.US);
        if (n.startsWith("A30M")) return "A30M";
        if (n.contains("OBDLINK LX")) return "OBDLink LX";
        return "Other adapter";
    }

    static final long WAIT_MS = 30000, RUN_MS = 60000;
    private boolean parked;
    synchronized void armParked() {
        if (phase != Phase.NEW || parked) throw new IllegalStateException("Test already started");
        parked = true;
        row("parked_test", "30 s observation then one read-only attempt for up to 60 s");
    }
    synchronized boolean parkedActive() { return parked && phase != Phase.DONE; }
    synchronized boolean wasParked() { return parked; }
    synchronized boolean inStartWindow(long now) {
        return parked && phase == Phase.NEW && now - started >= WAIT_MS && now - started < WAIT_MS + 8000;
    }
    synchronized long waitRemaining(long now) { return Math.max(0, started + WAIT_MS - now); }

    synchronized void begin(boolean inspect) {
        begin(inspect ? Method.INSPECT : Method.EXPLICIT);
    }

    synchronized void begin(Method requested) {
        if (phase != Phase.NEW) return;
        if (parked != (requested == Method.PARKED)) {
            finish("Cancelled | Invalid parked test selection");
            return;
        }
        if (requested == Method.WATCH) {
            finish("Cancelled | Link watch has its own start");
            return;
        }
        method = requested;
        boolean inspect = method == Method.INSPECT;
        row("operation", method.label);
        label = relay() ? "Phone relay" : family(device);
        row("family", label);
        try { type = typeName(device.getType()); } catch (RuntimeException ignored) { }
        row("type", type);
        int state;
        try { state = device.getBondState(); }
        catch (RuntimeException e) { finish("BOND STATE | " + e.getClass().getSimpleName()); return; }
        bond = bondName(state);
        if (state == BluetoothDevice.BOND_BONDED && pairingStarted < 0)
            lastReason = "Existing bond reused";
        row("initial_bond", bond);
        cached();
        try {
            if (inspect) {
                phase = Phase.INSPECT;
                boolean accepted = device.fetchUuidsWithSdp();
                row("fetchUuidsWithSdp", Boolean.toString(accepted));
                if (!accepted) finish("SDP unavailable | See cached services");
            } else if (state == BluetoothDevice.BOND_BONDED) {
                ready();
            } else if (method.pairedOnly()) {
                finish("PAIR FIRST | This test requires an existing bond");
            } else if (method == Method.SOCKET) {
                phase = Phase.READY;
                row("pairing", "Android can request pairing when the secure socket opens");
            } else {
                phase = Phase.PAIR;
                pairingStarted = SystemClock.elapsedRealtime();
                if (state == BluetoothDevice.BOND_BONDING) {
                    create = "Already bonding";
                    row("createBond", create);
                } else {
                    boolean accepted = device.createBond();
                    create = Boolean.toString(accepted);
                    row("createBond", create);
                    if (!accepted) finish("PAIRING FAILED | Android declined createBond");
                }
            }
        } catch (RuntimeException e) {
            String failure = e.getClass().getSimpleName();
            if (!inspect) create = failure;
            row(inspect ? "fetchUuidsWithSdp" : "createBond", failure);
            finish((inspect ? "SDP unavailable | " : "PAIRING FAILED | ") + failure);
        }
    }

    private void cached() {
        try { services("Cache", device.getUuids()); }
        catch (RuntimeException e) { row("cache_error", e.getClass().getSimpleName()); }
    }

    private void services(String origin, Parcelable[] values) {
        Set<UUID> batch = new LinkedHashSet<>();
        if (values != null) for (Parcelable p : values) {
            if (p instanceof ParcelUuid) batch.add(((ParcelUuid)p).getUuid());
        }
        row("uuids_" + origin, batch.isEmpty() ? "No UUIDs returned" : batch.toString());
        seen.addAll(batch);
        services = (seen.contains(SPP) ? "SPP listed" : "SPP unconfirmed") +
                "  |  " + seen.size() + " UUIDs seen (may be cached)";
        StringBuilder b = new StringBuilder();
        for (UUID id : seen) b.append("\n  ").append(id).append(SPP.equals(id) ? "  SPP" : "");
        list = b.toString();
    }

    synchronized void uuids(BluetoothDevice from, Parcelable[] values) {
        if (!device.equals(from) || phase == Phase.DONE) return;
        services("broadcast", values);
        if (phase == Phase.INSPECT) finish("SERVICE CHECK | " + services);
    }

    synchronized void bondChanged(BluetoothDevice from, int previous, int next) {
        bondChanged(from, previous, next, false, -1, false);
    }

    synchronized void bondChanged(BluetoothDevice from, int previous, int next,
                                  boolean reasonPresent, int reason, boolean kitKat) {
        if (!device.equals(from) || phase == Phase.DONE) return;
        bond = bondName(previous) + " -> " + bondName(next);
        row("bond_change", bond);
        lastReason = reasonPresent ? "Raw " + reason + (kitKat ? " / AOSP 4.4.2: " + aospReason(reason) : "") : "Extra absent";
        row("bond_reason", lastReason);
        if (pairingStarted >= 0) row("pairing_elapsed_ms", Long.toString(SystemClock.elapsedRealtime() - pairingStarted));
        if (phase != Phase.PAIR) return;
        if (next == BluetoothDevice.BOND_BONDED) {
            cached();
            ready();
        } else if (next == BluetoothDevice.BOND_NONE) {
            finish("PAIRING FAILED | Android reported BOND_NONE");
        }
        // A missing state extra is inconclusive. Wait for a valid state or timeout.
    }

    private void ready() {
        phase = Phase.READY;
        success("Android bonded");
    }

    synchronized void timeout() {
        if (phase == Phase.PAIR) finish("PAIRING TIMEOUT | Check Android prompt");
        else if (phase == Phase.INSPECT) finish("SDP TIMEOUT | Services inconclusive");
    }

    static final long WATCH_MS = 90000, WATCH_LEAD_MS = 5000, WATCH_SCREEN_LEAD_MS = 30000;

    /** Feeds the passive link record for the selected adapter. Never changes the phase. */
    synchronized void link(LinkWatch.Kind kind) { link(kind, SystemClock.elapsedRealtime()); }
    synchronized void link(LinkWatch.Kind kind, long now) {
        if (phase != Phase.DONE) watch.add(kind, now);
    }

    /** Notes which screen is in front while a parked test is armed. Only changes are logged. */
    synchronized void screen(String component) { screen(component, SystemClock.elapsedRealtime()); }
    synchronized void screen(String component, long now) {
        if (phase != Phase.DONE && watch.mark(component, now)) row("foreground", component);
    }

    /** Kia link cycles seen for this adapter before the given time with no app socket open. */
    synchronized int externalCycles(long before) { return watch.externalCycles(before); }

    /**
     * Test G. Watches an existing bond and does nothing else: no socket, no pairing and no
     * service request. The lead-in is logged but not scored, so screen changes can settle.
     */
    synchronized void beginWatch(String state, long leadMs) { beginWatch(state, leadMs, SystemClock.elapsedRealtime()); }
    synchronized void beginWatch(String state, long leadMs, long now) {
        if (phase != Phase.NEW || parked) throw new IllegalStateException("Test already started");
        method = Method.WATCH;
        row("operation", method.label);
        label = family(device);
        row("family", label);
        try { type = typeName(device.getType()); } catch (RuntimeException ignored) { }
        row("type", type);
        int bondState;
        try { bondState = device.getBondState(); }
        catch (RuntimeException e) { finish("BOND STATE | " + e.getClass().getSimpleName()); return; }
        bond = bondName(bondState);
        row("initial_bond", bond);
        cached();
        if (bondState != BluetoothDevice.BOND_BONDED) {
            finish("PAIR FIRST | This test requires an existing bond");
            return;
        }
        lastReason = "Existing bond observed only";
        condition = state;
        watchArmed = now;
        watchFrom = now + leadMs;
        watchUntil = watchFrom + WATCH_MS;
        phase = Phase.WATCH;
        row("watch_condition", state);
        row("watch_plan", "Passive. No socket, pairing or service request. Lead-in "
                + leadMs / 1000 + " s, then " + WATCH_MS / 1000 + " s scored");
    }

    synchronized boolean watching() { return phase == Phase.WATCH; }
    synchronized long watchRemaining(long now) { return phase == Phase.WATCH ? Math.max(0, watchUntil - now) : 0; }

    synchronized String watchStatus(long now) {
        if (phase != Phase.WATCH) return result;
        if (now < watchFrom)
            return "LINK WATCH | Get the screen ready | Scoring starts in " + ((watchFrom - now + 999) / 1000) + " s";
        LinkWatch.Summary s = watch.window(watchFrom, now);
        return "LINK WATCH | " + ((watchUntil - now + 999) / 1000) + " s left | "
                + (s.quiet() ? "quiet so far" : s.cycles() == 0 ? "Activity detected" : s.cycles() + " Kia link cycles so far");
    }

    synchronized void finishWatch() { finishWatch(SystemClock.elapsedRealtime()); }
    synchronized void finishWatch(long now) {
        if (phase != Phase.WATCH) return;
        if (now < watchFrom) {
            row("watch_scored_ms", "0");
            row("watch_verdict", "NOT SCORED");
            finish("LINK WATCH | Stopped before scoring began");
            return;
        }
        long end = Math.min(now, watchUntil);
        LinkWatch.Summary lead = watch.window(watchArmed, watchFrom - 1);
        LinkWatch.Summary s = watch.window(watchFrom, end);
        row("watch_scored_ms", Long.toString(end - watchFrom));
        row("watch_profile_other", Integer.toString(s.profileOther));
        row("watch_link_downs", Integer.toString(s.linkDowns));
        row("watch_uuid_count", Integer.toString(s.uuids));
        row("watch_leadin", lead.text());
        row("watch_link_ups", Integer.toString(s.linkUps));
        row("watch_profile_attempts", "audio=" + s.audio + " hands_free=" + s.handsFree + " connected=" + s.connected);
        row("watch_gaps_ms", s.gaps.toString());
        row("watch_teardown_ms", s.tails.toString());
        for (String screen : s.screens) row("watch_by_screen", screen);
        if (end < watchUntil) {
            row("watch_verdict", "NOT SCORED");
            finish("LINK WATCH | NOT SCORED | Stopped early after " + (end - watchFrom) / 1000 + " s");
            return;
        }
        row("watch_verdict", s.verdict());
        success("Link watch complete");
        finish("LINK WATCH | " + s.text());
    }

    /** Remembers when and how a serial open or stream failed. The first report wins. */
    synchronized void failure(long at, boolean local, boolean opening) {
        if (phase == Phase.DONE || failAt >= 0) return;
        failAt = at;
        failLocal = local;
        failOpening = opening;
    }

    /** Call after the post-close observation so a late link-down notice is included. */
    synchronized String lossClass() {
        if (failAt >= 0) {
            if (relay()) loss = failLocal ? "LOCAL" : "PHONE_RELAY_ENDED";
            else loss = watch.classify(failAt, failLocal, failOpening);
        }
        return loss;
    }

    /** Short plain-language hypothesis for the status line. Empty unless the evidence is specific. */
    synchronized String lossHint() {
        if (loss.startsWith("KIA_AUTOCONNECT_TEARDOWN")) return "Timing suggests Kia auto-connect";
        if (loss.startsWith("KIA_TEARDOWN_DURING_OPEN")) return "Timing suggests Kia auto-connect during open";
        return "";
    }

    synchronized Phase phase() { return phase; }
    synchronized boolean socketOnly() { return method == Method.SOCKET; }
    synchronized void handoff() {
        if (phase != Phase.READY) throw new IllegalStateException("Adapter is not ready for serial");
        phase = Phase.SERIAL;
    }

    synchronized void success(String milestone) {
        if (phase == Phase.DONE || milestone.equals(last)) return;
        last = milestone;
        row("last_success", last);
    }

    synchronized void finish(String message) {
        if (phase == Phase.DONE) return;
        phase = Phase.DONE;
        result = message;
        row("final_stage", last);
        row("outcome", message);
        row("duration_ms", Long.toString(SystemClock.elapsedRealtime() - started));
        if (log != null) try { log.close(); } catch (IOException ignored) { }
    }

    synchronized String familyLabel() { return label; }
    synchronized String outcome() { return result; }
    synchronized String summary() {
        return label + "  |  " + type + "  |  " + bond + "  |  createBond: " + create +
                "\nBond reason: " + lastReason + "\nLast success: " + last + "  |  " + services +
                (condition.isEmpty() ? "" : "\nLink watch: " + condition) +
                (loss.isEmpty() ? "" : "\nLink loss: " + loss) +
                (log == null ? "\nCSV unavailable for this attempt" :
                "\nCSV: " + log.file().getName() + " " + log.error());
    }
    synchronized String serviceList() { return list.isEmpty() ? "\n  No UUIDs reported" : list; }
}
