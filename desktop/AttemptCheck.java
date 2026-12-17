package com.fortegt.obd;

import android.bluetooth.BluetoothDevice;
import android.os.ParcelUuid;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.UUID;
import static android.bluetooth.BluetoothDevice.*;
import static com.fortegt.obd.BluetoothAttempt.Phase.*;

/** Desktop tests using fake Bluetooth calls and real, asynchronous app CSV files. */
public final class AttemptCheck {
    private static BluetoothAttempt start(BluetoothDevice d, boolean inspect) {
        BluetoothAttempt a = new BluetoothAttempt(d, null);
        a.begin(inspect);
        return a;
    }

    public static void main(String[] args) throws Exception {
        if (!AttemptCheck.class.desiredAssertionStatus()) throw new AssertionError("Run with -ea");
        BluetoothDevice d = new BluetoothDevice(), other = new BluetoothDevice();
        d.name = "A30M-PRIVATE-SERIAL";
        File dir = Files.createTempDirectory("bt-attempt").toFile();
        CsvLog log = new CsvLog(dir);
        BluetoothAttempt a = new BluetoothAttempt(d, log);
        a.begin(false);
        assert d.calls == 1 && d.fetches == 0 && a.phase() == PAIR;
        a.bondChanged(other, BOND_NONE, BOND_BONDED);
        a.bondChanged(d, BOND_NONE, -1);
        assert a.phase() == PAIR;
        a.bondChanged(d, BOND_NONE, BOND_BONDING);
        a.bondChanged(d, BOND_BONDING, BOND_NONE, true, 5, true);
        assert a.phase() == DONE && a.outcome().contains("BOND_NONE");
        a.bondChanged(d, BOND_NONE, BOND_BONDED);
        assert a.phase() == DONE;
        ByteArrayOutputStream copy = new ByteArrayOutputStream();
        log.copyTo(copy);
        String csv = copy.toString("UTF-8");
        assert csv.contains("BONDING -> NONE") && csv.contains("PAIRING FAILED");
        assert csv.contains("createBond\",\"true") && csv.contains("final_stage") && csv.contains("duration_ms");
        assert csv.contains("Raw 5 / AOSP 4.4.2: Discovery in progress") && csv.contains("pairing_elapsed_ms");
        assert csv.contains("Extra absent");
        assert csv.contains("A30M") && !csv.contains("PRIVATE") && !csv.contains("0100");
        assert log.file().delete() && dir.delete();
        System.out.println("PASS bond rejection, unrelated and missing states, immediate export, device redaction");
        d.accept = false;
        assert start(d,false).outcome().contains("declined");
        d.denied = true;
        assert start(d,false).outcome().contains("SecurityException");
        d.denied = false;
        d.accept = true;
        a = start(d,false);
        a.timeout();
        a.bondChanged(d,BOND_BONDING,BOND_BONDED);
        assert a.outcome().contains("TIMEOUT") && a.phase() == DONE;
        a = start(d,false);
        a.finish("cancelled");
        a.bondChanged(d,BOND_BONDING,BOND_BONDED);
        assert a.outcome().equals("cancelled");
        d.bond = BOND_BONDING;
        int before = d.calls;
        a = start(d,false);
        assert a.phase() == PAIR && d.calls == before;
        a.bondChanged(d,BOND_BONDING,BOND_BONDED);
        assert a.phase() == READY;
        a.handoff();
        a.timeout();
        assert a.phase() == SERIAL;
        a.finish("test complete");
        d.bond = BOND_BONDED;
        a = start(d,false);
        assert a.phase() == READY && d.fetches == 0 && d.calls == before;
        System.out.println("PASS immediate refusal, permissions, timeout, cancel, in-progress and existing bonds");
        ParcelUuid spp = new ParcelUuid(BluetoothAttempt.SPP);
        ParcelUuid vendor = new ParcelUuid(UUID.randomUUID());
        d.bond = BOND_NONE;
        d.ids = new ParcelUuid[]{vendor};
        a = start(d,true);
        assert d.fetches == 1 && d.calls == before && a.phase() == INSPECT;
        a.uuids(other,new ParcelUuid[]{spp});
        assert a.phase() == INSPECT && a.summary().contains("SPP unconfirmed");
        a.bondChanged(d,BOND_BONDING,BOND_BONDED);
        assert a.phase() == INSPECT;
        a.uuids(d,new ParcelUuid[]{spp,spp});
        assert a.phase() == DONE && a.outcome().contains("SPP listed") && a.summary().contains("2 UUIDs");
        a = start(d,true);
        a.timeout();
        a.uuids(d,new ParcelUuid[]{spp});
        assert a.outcome().contains("TIMEOUT") && !a.summary().contains("SPP listed");
        d.ids = null;
        a = start(d,true);
        a.uuids(d,null);
        assert a.outcome().contains("unconfirmed");
        d.accept = false;
        assert start(d,true).outcome().contains("unavailable") && d.calls == before;
        assert BluetoothAttempt.typeName(1).equals("Classic") && BluetoothAttempt.typeName(2).equals("LE");
        assert BluetoothAttempt.typeName(3).equals("Dual") && BluetoothAttempt.typeName(0).equals("Unknown");
        System.out.println("PASS inspect only, device filtering, UUID merging, null results, late callbacks and type labels");

        a = new BluetoothAttempt(d,null);
        a.begin(BluetoothAttempt.Method.BONDED);
        assert a.phase() == DONE && a.outcome().contains("requires an existing bond") && d.calls == before;
        a = new BluetoothAttempt(d,null);
        a.begin(BluetoothAttempt.Method.SOCKET);
        assert a.phase() == READY && d.calls == before;
        a.handoff();
        a.socketOpening();
        a.bondChanged(d,BOND_BONDING,BOND_NONE,true,44,true);
        assert a.phase() == SERIAL && a.summary().contains("Raw 44 / AOSP 4.4.2: Unmapped");
        a.finish("Closed");
        assert a.recentEvents().contains("pairing_elapsed_ms");
        System.out.println("PASS bonded-only refusal and secure socket bond observation");

        assert BluetoothAttempt.Method.PARKED.pairedOnly();
        a = new BluetoothAttempt(d,null);
        a.armParked();
        long start = a.waitRemaining(0) - BluetoothAttempt.WAIT_MS;
        assert a.parkedActive() && !a.inStartWindow(start+29999);
        assert a.inStartWindow(start+30000) && !a.inStartWindow(start+38000);
        a.begin(BluetoothAttempt.Method.PARKED);
        assert a.phase() == DONE && !a.parkedActive() && d.calls == before;
        d.bond = BOND_BONDED;
        a = new BluetoothAttempt(d,null);
        a.armParked();
        a.finish("Cancelled");
        assert !a.inStartWindow(start+31000) && !a.parkedActive();
        a = new BluetoothAttempt(d,null);
        a.armParked();
        a.begin(BluetoothAttempt.Method.PARKED);
        assert a.phase() == READY && d.calls == before && !a.socketOnly();
        a.handoff();
        assert a.parkedActive();
        a.finish("done");
        assert !a.parkedActive();
        System.out.println("PASS parked test window, existing bond, refusal, cancellation and stop");

        // 0.4.5 test G. The watch may only listen: no bond request, no service request, no socket.
        assert BluetoothAttempt.Method.WATCH.pairedOnly() && a.wasParked();
        int bonds = d.calls, lookups = d.fetches;
        d.socket = null;
        d.bond = BOND_NONE;
        a = new BluetoothAttempt(d,null);
        a.beginWatch("Forte OBD in front",5000,1000);
        assert a.phase() == DONE && !a.watching() && a.outcome().contains("requires an existing bond");
        d.bond = BOND_BONDED;
        a = new BluetoothAttempt(d,null);
        a.begin(BluetoothAttempt.Method.WATCH);
        assert a.phase() == DONE && a.outcome().contains("own start");
        a = new BluetoothAttempt(d,null);
        a.armParked();
        try { a.beginWatch("x",5000,0); throw new AssertionError("A parked attempt must not become a watch"); }
        catch (IllegalStateException expected) { assert a.wasParked(); }
        a.finish("done");

        dir = Files.createTempDirectory("bt-watch").toFile();
        log = new CsvLog(dir);
        a = new BluetoothAttempt(d,log);
        a.beginWatch("Kia Bluetooth Connections screen in front",BluetoothAttempt.WATCH_SCREEN_LEAD_MS,100000);
        assert a.phase() == WATCH && a.watching() && a.watchRemaining(100000) == 120000;
        assert a.watchStatus(100000).equals("LINK WATCH | Get the screen ready | Scoring starts in 30 s");
        a.screen("com.fortegt.obd/.DashboardActivity",100000);
        a.screen("com.fortegt.obd/.DashboardActivity",100500);
        // One Kia cycle while the user is still navigating. It must not count against the scored window.
        a.link(LinkWatch.Kind.ACL_UP,101000);
        a.link(LinkWatch.Kind.UUID,101100);
        a.link(LinkWatch.Kind.A2DP_CONNECTING,101140);
        a.link(LinkWatch.Kind.A2DP_DOWN,101160);
        a.link(LinkWatch.Kind.ACL_DOWN,101260);
        a.screen("com.android.btsettings/com.android.settings2.bluetooth.BluetoothSettings",110000);
        assert a.externalCycles(Long.MAX_VALUE) == 1;
        assert a.watchStatus(131000).equals("LINK WATCH | 89 s left | quiet so far");
        a.begin(BluetoothAttempt.Method.BONDED);
        a.timeout();
        assert a.phase() == WATCH;
        try { a.handoff(); throw new AssertionError("A watch must never hand off to a serial session"); }
        catch (IllegalStateException expected) { assert a.phase() == WATCH; }
        a.finishWatch(230000);
        assert a.phase() == DONE && !a.watching() && a.watchRemaining(230000) == 0;
        assert a.outcome().equals("LINK WATCH | QUIET | no link or profile activity for 90 s") : a.outcome();
        assert a.summary().contains("Link watch: Kia Bluetooth Connections screen in front");
        a.link(LinkWatch.Kind.ACL_UP,231000);
        a.finishWatch(240000);
        copy = new ByteArrayOutputStream();
        log.copyTo(copy);
        csv = copy.toString("UTF-8");
        assert csv.contains("\"operation\",\"G · Link watch (passive, parked)\"") && csv.contains("\"initial_bond\",\"BONDED\"");
        assert csv.contains("\"watch_condition\",\"Kia Bluetooth Connections screen in front\"");
        assert csv.contains("Passive. No socket, pairing or service request. Lead-in 30 s, then 90 s scored");
        assert csv.contains("\"watch_leadin\",\"KIA AUTO-CONNECT ACTIVE | 1 cycle in 30 s | audio only | link dropped 100 ms after the attempt ended (median)\"");
        assert csv.contains("\"watch_link_ups\",\"0\"") && csv.contains("\"watch_profile_attempts\",\"audio=0 hands_free=0 connected=0\"");
        assert csv.contains("\"watch_verdict\",\"QUIET\"") && csv.contains("\"last_success\",\"Link watch complete\"");
        assert csv.contains("\"watch_by_screen\",\"com.android.btsettings/com.android.settings2.bluetooth.BluetoothSettings | 90 s | 0 link-ups | 0 profile attempts\"");
        assert csv.indexOf("\"foreground\",\"com.fortegt.obd/.DashboardActivity\"") == csv.lastIndexOf("\"foreground\",\"com.fortegt.obd/.DashboardActivity\"");
        assert csv.contains("\"foreground\",\"com.android.btsettings/com.android.settings2.bluetooth.BluetoothSettings\"");
        assert !csv.contains("secure_rfcomm") && !csv.contains("createBond") && !csv.contains("fetchUuidsWithSdp") && !csv.contains("\"reply\"");
        assert log.file().delete() && dir.delete();

        a = new BluetoothAttempt(d,null);
        a.beginWatch("Forte OBD in front",BluetoothAttempt.WATCH_LEAD_MS,0);
        for (int i = 0; i < 4; i++) {
            long t = 6000 + i * 5100L;
            a.link(LinkWatch.Kind.ACL_UP,t);
            a.link(LinkWatch.Kind.UUID,t+107);
            a.link(LinkWatch.Kind.A2DP_CONNECTING,t+146);
            a.link(LinkWatch.Kind.A2DP_DOWN,t+166);
            a.link(LinkWatch.Kind.ACL_DOWN,t+264);
        }
        assert a.watchStatus(30000).equals("LINK WATCH | 65 s left | 4 Kia link cycles so far");
        a.finishWatch(96000);
        assert a.outcome().equals("LINK WATCH | KIA AUTO-CONNECT ACTIVE | 4 cycles in 90 s | median gap 5.1 s | audio only"
                + " | link dropped 98 ms after the attempt ended (median)") : a.outcome();
        a = new BluetoothAttempt(d,null);
        a.beginWatch("Other",5000,0);
        a.finishWatch(4000);
        assert a.outcome().equals("LINK WATCH | Stopped before scoring began");
        dir = Files.createTempDirectory("bt-watch-partial").toFile();
        log = new CsvLog(dir);
        a = new BluetoothAttempt(d,log);
        a.beginWatch("Other",5000,0);
        a.finishWatch(50000);
        assert a.outcome().equals("LINK WATCH | NOT SCORED | Stopped early after 45 s") : a.outcome();
        copy = new ByteArrayOutputStream();
        log.copyTo(copy);
        csv = copy.toString("UTF-8");
        assert csv.contains("\"watch_verdict\",\"NOT SCORED\"") && csv.contains("\"watch_scored_ms\",\"45000\"");
        assert !csv.contains("\"watch_verdict\",\"QUIET\"") && !csv.contains("Link watch complete");
        assert log.file().delete() && dir.delete();
        a = new BluetoothAttempt(d,null);
        a.beginWatch("Other",5000,0);
        a.link(LinkWatch.Kind.HFP_DOWN,5001);
        a.finishWatch(95000);
        assert a.outcome().contains("PROFILE ACTIVITY WITHOUT START") : a.outcome();
        assert d.calls == bonds && d.fetches == lookups;
        System.out.println("PASS link watch is passive, scores only after the lead-in, splits by screen and stops cleanly");

        // 0.4.5 loss classification through the attempt. The first failure report wins.
        a = new BluetoothAttempt(d,null);
        a.begin(BluetoothAttempt.Method.BONDED);
        a.handoff();
        assert a.lossClass().isEmpty() && a.lossHint().isEmpty();
        a.link(LinkWatch.Kind.ACL_UP,0);
        a.link(LinkWatch.Kind.UUID,149);
        a.link(LinkWatch.Kind.SOCKET_OPEN,167);
        a.link(LinkWatch.Kind.A2DP_CONNECTING,203);
        a.link(LinkWatch.Kind.A2DP_DOWN,230);
        a.failure(322,false,false);
        a.failure(999,true,false);
        a.link(LinkWatch.Kind.ACL_DOWN,327);
        assert a.lossClass().startsWith("KIA_AUTOCONNECT_TEARDOWN | Kia audio attempt ended 92 ms before the loss | link-down notice 5 ms after");
        assert a.lossHint().equals("Timing suggests Kia auto-connect") && a.summary().contains("Link loss: KIA_AUTOCONNECT_TEARDOWN");
        a.finish("Adapter link ended during 0100");
        a = new BluetoothAttempt(d,null);
        a.begin(BluetoothAttempt.Method.BONDED);
        a.handoff();
        a.failure(500,true,false);
        assert a.lossClass().startsWith("LOCAL |") && a.lossHint().isEmpty();
        a.finish("Disconnected");
        System.out.println("PASS loss classification through the attempt, first report wins, local stops stay local");

        DiscoveryDrain drain = new DiscoveryDrain(1000,350,true);
        assert drain.check(1000,true) == DiscoveryDrain.Result.WAIT;
        drain.discoveryFinished();
        assert drain.check(1100,true) == DiscoveryDrain.Result.WAIT;
        assert drain.check(1200,false) == DiscoveryDrain.Result.WAIT;
        assert drain.check(1549,false) == DiscoveryDrain.Result.WAIT;
        assert drain.check(1550,false) == DiscoveryDrain.Result.READY;
        drain = new DiscoveryDrain(1000,350,true);
        assert drain.check(1000,false) == DiscoveryDrain.Result.WAIT;
        assert drain.check(1999,false) == DiscoveryDrain.Result.WAIT;
        assert drain.check(2000,false) == DiscoveryDrain.Result.READY;
        drain = new DiscoveryDrain(1000,350,true);
        assert drain.check(1000,false) == DiscoveryDrain.Result.WAIT;
        assert drain.check(1200,true) == DiscoveryDrain.Result.WAIT;
        assert drain.check(6999,true) == DiscoveryDrain.Result.WAIT;
        assert drain.check(7000,true) == DiscoveryDrain.Result.TIMED_OUT;
        System.out.println("PASS discovery shutdown, missing broadcast, resumed discovery and timeout");
    }
}
