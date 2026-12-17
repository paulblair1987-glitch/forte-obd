package com.fortegt.obd;

import java.io.BufferedReader;
import java.io.File;
import java.io.FileInputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static com.fortegt.obd.LinkWatch.Kind.*;

/**
 * JVM test for the passive link record. Part one uses synthetic sequences. Part two replays the
 * link timing recorded on the Gen5W on 2026-12-15 (test/fixtures/link-replay.tsv).
 * A replay checks the analysis against real exports. It does not exercise the radio.
 */
public final class LinkWatchTest {
    private static int assertions;

    private static void check(boolean ok, String what) {
        assertions++;
        if (!ok) throw new AssertionError(what);
    }

    private static void synthetic() {
        // One Kia cycle with nothing else going on: link up, services, audio attempt, link down.
        LinkWatch w = new LinkWatch();
        check(w.window(0, 90000).quiet() && w.window(0, 90000).verdict().equals("QUIET"), "empty window is quiet");
        check(w.window(0, 90000).text().equals("QUIET | no link or profile activity for 90 s"), "quiet text");
        long[] starts = {1000, 6100, 11300, 16400};
        for (long t : starts) {
            w.add(ACL_UP, t);
            w.add(UUID, t + 107);
            w.add(A2DP_CONNECTING, t + 146);
            w.add(A2DP_DOWN, t + 166);
            w.add(ACL_DOWN, t + 264);
        }
        LinkWatch.Summary s = w.window(0, 20000);
        check(s.linkUps == 4 && s.linkDowns == 4 && s.uuids == 4 && s.audio == 4 && s.handsFree == 0, "counts");
        check(s.cycles() == 4 && s.gaps.equals(Arrays.asList(5100L, 5200L, 5100L)), "gaps " + s.gaps);
        check(s.tails.equals(Arrays.asList(98L, 98L, 98L, 98L)), "tails " + s.tails);
        check(s.verdict().equals("KIA AUTO-CONNECT ACTIVE") && s.pattern().equals("audio only"), "verdict");
        check(s.text().equals("KIA AUTO-CONNECT ACTIVE | 4 cycles in 20 s | median gap 5.1 s | audio only"
                + " | link dropped 98 ms after the attempt ended (median)"), s.text());
        check(w.externalCycles(Long.MAX_VALUE) == 4 && w.externalCycles(6100) == 1, "external cycles");
        // A window that starts after the activity is quiet again.
        check(w.window(17000, 107000).quiet(), "later window quiet");
        // Scoring excludes the lead-in.
        check(w.window(6000, 20000).linkUps == 3, "lead-in excluded");

        // Hands-free then audio, as seen when no phone holds the hands-free slot.
        w = new LinkWatch();
        w.add(ACL_UP, 100); w.add(UUID, 205); w.add(HFP_CONNECTING, 260); w.add(HFP_DOWN, 300);
        w.add(A2DP_CONNECTING, 494); w.add(A2DP_DOWN, 545); w.add(ACL_DOWN, 645);
        s = w.window(0, 1000);
        check(s.pattern().equals("hands-free then audio") && s.tails.equals(Arrays.asList(100L)), "hfp pattern");

        // Link activity with no profile broadcast is reported as such, never as quiet.
        w = new LinkWatch();
        w.add(ACL_UP, 10); w.add(ACL_DOWN, 300);
        check(w.window(0, 1000).verdict().equals("LINK ACTIVITY WITHOUT PROFILE BROADCAST"), "bare link verdict");
        w = new LinkWatch();
        w.add(A2DP_CONNECTING, 10); w.add(A2DP_DOWN, 40);
        check(w.window(0, 1000).cycles() == 1 && !w.window(0, 1000).quiet(), "profile-only counts as a cycle");
        w.add(A2DP_CONNECTED, 50);
        check(w.window(0, 1000).text().contains("CONNECTED 1x"), "connected is reported");

        // An app socket makes a cycle internal: it is not counted as a passive Kia cycle.
        w = new LinkWatch();
        w.add(ACL_UP, 0); w.add(SOCKET_OPEN, 150); w.add(ACL_DOWN, 400);
        check(w.externalCycles(Long.MAX_VALUE) == 0, "socket cycle is not external");

        // Screen marks split the window and ignore repeats.
        w = new LinkWatch();
        check(w.mark("com.fortegt.obd/.DashboardActivity", 0) && !w.mark("com.fortegt.obd/.DashboardActivity", 500), "repeat mark");
        w.add(ACL_UP, 1000); w.add(A2DP_CONNECTING, 1100); w.add(A2DP_DOWN, 1150); w.add(ACL_DOWN, 1250);
        check(w.mark("com.android.btsettings/com.android.settings2.bluetooth.BluetoothSettings", 5000), "new mark");
        s = w.window(0, 95000);
        check(s.screens.size() == 2, "segments " + s.screens);
        check(s.screens.get(0).equals("com.fortegt.obd/.DashboardActivity | 5 s | 1 link-ups | 1 profile attempts"), s.screens.get(0));
        check(s.screens.get(1).equals("com.android.btsettings/com.android.settings2.bluetooth.BluetoothSettings | 90 s | 0 link-ups | 0 profile attempts"), s.screens.get(1));
        w = new LinkWatch();
        check(w.window(0, 10000).screens.equals(Arrays.asList("not sampled | 10 s | 0 link-ups | 0 profile attempts")), "unsampled segment");
        check(w.mark(null, 1) && w.window(0, 10).screens.size() == 2, "null label tolerated");

        // Loss classification.
        w = new LinkWatch();
        w.add(ACL_UP, 0); w.add(UUID, 149); w.add(SOCKET_OPEN, 167); w.add(A2DP_CONNECTING, 203);
        w.add(A2DP_DOWN, 230); w.add(ACL_DOWN, 327);
        String c = w.classify(322, false, false);
        check(c.startsWith("KIA_AUTOCONNECT_TEARDOWN | Kia audio attempt ended 92 ms before the loss | link-down notice 5 ms after"), c);
        check(c.endsWith("UUID broadcast 173 ms before"), c);
        check(w.classify(322, true, false).startsWith("LOCAL |"), "local stop wins");
        check(w.classify(322, false, true).startsWith("KIA_TEARDOWN_DURING_OPEN |"), "opening variant");
        check(w.classify(230 + LinkWatch.TEARDOWN_MS, false, false).startsWith("KIA_AUTOCONNECT_TEARDOWN"), "edge inside");
        check(w.classify(231 + LinkWatch.TEARDOWN_MS, false, false).startsWith("PROFILE_ATTEMPT_NEARBY"), "edge outside");
        check(w.classify(230 + LinkWatch.NEARBY_MS + 1, false, false).startsWith("STREAM_ENDED_NO_LINK_EVENT"), "far away");
        // The same link loss with no profile broadcast is a different finding.
        w = new LinkWatch();
        w.add(ACL_UP, 0); w.add(SOCKET_OPEN, 150); w.add(ACL_DOWN, 30000);
        c = w.classify(29995, false, false);
        check(c.startsWith("LINK_DOWN_WITHOUT_PROFILE_ACTIVITY | no Kia profile broadcast in the prior 5000 ms | link-down notice 5 ms after"), c);
        w = new LinkWatch();
        check(w.classify(500, false, true).startsWith("OPEN_FAILED_NO_LINK_EVENT"), "open with no events");
        check(w.classify(500, false, false).contains("no link-down notice observed"), "no notice text");
        w.add(HFP_CONNECTING, 100); w.add(HFP_DOWN, 140);
        check(w.classify(200, false, false).contains("Kia hands-free attempt ended 60 ms before"), "hands-free cause");

        // Android profile state mapping. Even incomplete profile notices invalidate a quiet verdict.
        check(LinkWatch.profile(true, 1) == A2DP_CONNECTING && LinkWatch.profile(true, 0) == A2DP_DOWN
                && LinkWatch.profile(true, 2) == A2DP_CONNECTED, "audio map");
        check(LinkWatch.profile(false, 1) == HFP_CONNECTING && LinkWatch.profile(false, 0) == HFP_DOWN
                && LinkWatch.profile(false, 2) == HFP_CONNECTED, "hands-free map");
        check(LinkWatch.profile(true, 3) == PROFILE_DISCONNECTING && LinkWatch.profile(false, -1) == PROFILE_UNKNOWN, "partial states");
        for (LinkWatch.Kind kind : new LinkWatch.Kind[]{HFP_DOWN,A2DP_DOWN,PROFILE_DISCONNECTING,PROFILE_UNKNOWN,A2DP_CONNECTED}) {
            w = new LinkWatch();
            w.add(kind, 1000);
            check(w.window(1000, 91000).verdict().equals("PROFILE ACTIVITY WITHOUT START"), "partial " + kind);
            check(w.window(1001, 91001).quiet(), "lead-in " + kind);
        }
        w = new LinkWatch();
        w.add(A2DP_DOWN,1010);
        check(!w.classify(1000,false,false).startsWith("KIA_"),"later event cannot be a preceding cause");
        w.add(ACL_DOWN,1040);
        check(w.classify(1050,false,false).contains("10 ms before"),"earlier notice");
        w = new LinkWatch();
        w.add(null, 5);
        check(w.events() == 0, "null kind ignored");
        for (int i = 0; i < 5000; i++) w.add(ACL_UP, i);
        check(w.events() == 2048, "bounded history");
        check(LinkWatch.median(new ArrayList<Long>()) == 0 && LinkWatch.median(Arrays.asList(4L, 2L)) == 3
                && LinkWatch.median(Arrays.asList(9L, 1L, 5L)) == 5, "median");

        // Factory screen names. Unknown or action-like names are never offered.
        check(ScreenNames.relevant("com.android.btsettings", "com.android.settings2.bluetooth.Anything"), "dedicated package");
        check(ScreenNames.relevant("com.android.settings", "com.android.settings.DeviceConnectionsActivity"), "relevant by name");
        check(!ScreenNames.relevant("com.android.settings", "com.android.settings.DisplaySettings"), "irrelevant");
        check(!ScreenNames.relevant("com.android.settings", null), "null class");
        check(Arrays.equals(ScreenNames.words("com.x.BluetoothPairingDialog"), new String[]{"bluetooth", "pairing", "dialog"}), "camel words");
        check(Arrays.equals(ScreenNames.words("BTSettingsActivity"), new String[]{"bt", "settings", "activity"}), "acronym words");
        check(!ScreenNames.risky("com.android.settings2.bluetooth.BluetoothSettings"), "settings is offered");
        check(!ScreenNames.risky("com.x.PairedDeviceListActivity") && !ScreenNames.risky("com.x.BluetoothAddressInfo"), "whole words only");
        for (String name : new String[]{"com.android.settings2.bluetooth.BluetoothPairingDialog", "com.x.DeleteDevicesActivity",
                "com.x.BluetoothAddNewDevice", "com.x.BluetoothSearchActivity", "com.x.FactoryResetActivity",
                "com.x.BluetoothPermissionRequest", "com.x.iP", "com.x.a", "com.x.bluetoothsettings", null})
            check(ScreenNames.risky(name), "must not be offered: " + name);
        check(ScreenNames.factory("com.android.btsettings") && !ScreenNames.factory("com.fortegt.obd")
                && !ScreenNames.factory(null), "factory packages only");
        check(ScreenNames.simple("a.b.C").equals("C") && ScreenNames.simple("C").equals("C") && ScreenNames.simple(null).isEmpty(), "simple name");
    }

    private static final Pattern BEFORE = Pattern.compile("attempt ended (\\d+) ms before the loss");
    private static final Pattern UUID_BEFORE = Pattern.compile("UUID broadcast (\\d+) ms before");
    private static final Pattern AFTER = Pattern.compile("link-down notice (-?\\d+) ms after");

    private static long number(Pattern p, String text) {
        Matcher m = p.matcher(text);
        if (!m.find()) throw new AssertionError("Missing " + p + " in " + text);
        return Long.parseLong(m.group(1));
    }

    private static void replay(File fixture) throws Exception {
        Map<String, List<String[]>> attempts = new LinkedHashMap<>();
        int sources = 0;
        try (BufferedReader in = new BufferedReader(new InputStreamReader(new FileInputStream(fixture), StandardCharsets.UTF_8))) {
            for (String line; (line = in.readLine()) != null; ) {
                if (line.startsWith("# SOURCE\t")) sources++;
                if (line.startsWith("#") || line.isEmpty()) continue;
                String[] f = line.split("\t", -1);
                check(f.length == 6, "fixture columns: " + line);
                String key = f[0] + " " + f[1];
                if (!attempts.containsKey(key)) attempts.put(key, new ArrayList<String[]>());
                attempts.get(key).add(f);
            }
        }
        check(sources == 23 && attempts.size() == 23, "23 recorded LX attempts, found " + attempts.size());

        int passive = 0, kia = 0, opened = 0;
        List<Long> audioToLoss = new ArrayList<>(), uuidToLoss = new ArrayList<>(), lossToNotice = new ArrayList<>();
        List<Long> passiveTails = new ArrayList<>();
        Map<String, String> classes = new LinkedHashMap<>();
        for (Map.Entry<String, List<String[]>> entry : attempts.entrySet()) {
            String version = entry.getKey().substring(0, 5);
            LinkWatch w = new LinkWatch();
            long connect = Long.MAX_VALUE, fail = -1;
            boolean local = false, opening = false, open = false;
            for (String[] f : entry.getValue()) {
                long t = Long.parseLong(f[3]);
                String kind = f[4];
                if (kind.equals("CONNECT_CALL")) connect = Math.min(connect, t);
                else if (kind.equals("OUTCOME")) continue;
                else if (kind.equals("IO_ERROR") || kind.equals("STATE_FAIL") || kind.equals("SOCKET_ERROR")) {
                    if (fail < 0) {
                        fail = t;
                        opening = kind.equals("SOCKET_ERROR");
                        local = f[5].contains("localStop=true");
                    }
                } else {
                    if (kind.equals("SOCKET_OPEN")) open = true;
                    w.add(LinkWatch.Kind.valueOf(kind), t);
                }
            }
            if (open) opened++;
            int cycles = w.externalCycles(connect);
            passive += cycles;
            if (cycles > 0 && connect != Long.MAX_VALUE) passiveTails.addAll(w.window(0, connect).tails);
            if (fail < 0) continue;
            String c = w.classify(fail, local, opening);
            classes.put(entry.getKey(), c);
            if (c.startsWith("KIA_")) kia++;
            if (version.equals("0.4.4") && c.startsWith("KIA_AUTOCONNECT_TEARDOWN")) {
                audioToLoss.add(number(BEFORE, c));
                lossToNotice.add(number(AFTER, c));
            }
            if (version.equals("0.4.3")) {
                // 0.4.3 did not log profile broadcasts or wait for the link-down notice. Never over-claim.
                check(c.startsWith("STREAM_ENDED_NO_LINK_EVENT") || c.startsWith("OPEN_FAILED_NO_LINK_EVENT"), entry.getKey() + " => " + c);
                if (c.contains("UUID broadcast")) uuidToLoss.add(number(UUID_BEFORE, c));
            }
        }
        // Hardware numbers, as independently recomputed from the raw exports.
        check(opened == 17, "17 of 23 attempts opened SPP, found " + opened);
        check(audioToLoss.equals(Arrays.asList(92L, 87L, 94L, 92L, 127L, 98L, 95L)), "audio-down to read error " + audioToLoss);
        check(lossToNotice.equals(Arrays.asList(5L, 5L, 2L, 2L, 8L, 2L, 3L)), "read error to link-down notice " + lossToNotice);
        check(uuidToLoss.equals(Arrays.asList(1797L, 161L, 151L, 155L, 153L, 155L, 149L, 155L)), "0.4.3 UUID to loss " + uuidToLoss);
        check(passive == 8, "8 Kia link cycles with no app socket, found " + passive);
        check(passiveTails.equals(Arrays.asList(98L, 90L, 99L, 101L, 99L, 100L, 94L)), "passive audio-down to link-down " + passiveTails);
        check(kia == 8, "7 stream losses and 1 failed open follow a Kia attempt, found " + kia);
        String collided = classes.get("0.4.4 2026-12-15T22-44-29.306Z");
        check(collided != null && collided.startsWith("KIA_TEARDOWN_DURING_OPEN | Kia audio attempt ended 133 ms before"), "open collision " + collided);
        String silent = classes.get("0.4.4 2026-12-15T22-45-18.015Z");
        check(silent != null && silent.startsWith("OPEN_FAILED_NO_LINK_EVENT"), "open without link " + silent);

        System.out.println("Replayed " + attempts.size() + " recorded LX attempts (hardware timing, 2026-12-15):");
        System.out.println("  Kia audio attempt ended -> serial read error, ms: " + audioToLoss + " median " + LinkWatch.median(audioToLoss));
        System.out.println("  Same interval with NO app socket open (passive cycles), ms: " + passiveTails + " median " + LinkWatch.median(passiveTails));
        System.out.println("  0.4.3 UUID broadcast -> loss, ms: " + uuidToLoss);
        for (Map.Entry<String, String> e : classes.entrySet())
            System.out.println("  " + e.getKey() + "  " + e.getValue().substring(0, e.getValue().indexOf(" |")));
    }

    public static void main(String[] args) throws Exception {
        if (!LinkWatchTest.class.desiredAssertionStatus()) throw new AssertionError("Run with -ea");
        synthetic();
        File fixture = new File(args.length > 0 ? args[0] : "test/fixtures/link-replay.tsv");
        if (fixture.isFile()) replay(fixture);
        else throw new AssertionError("Fixture not found: " + fixture + ". Pass its path as the first argument.");
        System.out.println("LinkWatchTest passed: " + assertions + " assertions");
    }
}
