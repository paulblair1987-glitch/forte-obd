package com.fortegt.obd;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Passive record of the link activity Android reports for one selected adapter.
 * Pure Java. It observes only. It never opens, closes or configures a connection.
 *
 * On the Gen5W the factory connection manager pages each bonded device, tries hands-free
 * and audio, then removes the link when both fail. A regular app sees that as ACL up,
 * a UUID broadcast, a profile attempt and ACL down. This class counts those cycles and
 * relates a lost serial stream to the nearest one. Times are monotonic milliseconds.
 */
final class LinkWatch {
    enum Kind {
        ACL_UP, ACL_DOWN, UUID,
        A2DP_CONNECTING, A2DP_CONNECTED, A2DP_DOWN,
        HFP_CONNECTING, HFP_CONNECTED, HFP_DOWN, PROFILE_DISCONNECTING, PROFILE_UNKNOWN,
        SOCKET_OPEN;

        boolean attempt() { return this == A2DP_CONNECTING || this == HFP_CONNECTING; }
        boolean profileDown() { return this == A2DP_DOWN || this == HFP_DOWN; }
        boolean profile() { return this != ACL_UP && this != ACL_DOWN && this != UUID && this != SOCKET_OPEN; }
    }

    /** A nearby profile disconnect is a timing signature, not evidence of who closed the link. */
    static final long TEARDOWN_MS = 400;
    /** A profile event this recently before a loss is reported, without attributing the loss. */
    static final long NEARBY_MS = 5000;
    /** How long after a loss a link-down notice still belongs to it. */
    static final long NOTICE_MS = 1000;
    private static final int LIMIT = 2048;

    private final List<Long> times = new ArrayList<>();
    private final List<Kind> kinds = new ArrayList<>();
    private final List<Long> markTimes = new ArrayList<>();
    private final List<String> markLabels = new ArrayList<>();

    /** Android profile states: 0 disconnected, 1 connecting, 2 connected, 3 disconnecting. */
    static Kind profile(boolean audio, int state) {
        switch (state) {
            case 0: return audio ? Kind.A2DP_DOWN : Kind.HFP_DOWN;
            case 1: return audio ? Kind.A2DP_CONNECTING : Kind.HFP_CONNECTING;
            case 2: return audio ? Kind.A2DP_CONNECTED : Kind.HFP_CONNECTED;
            case 3: return Kind.PROFILE_DISCONNECTING;
            default: return Kind.PROFILE_UNKNOWN;
        }
    }

    void add(Kind kind, long now) {
        if (kind == null) return;
        if (times.size() >= LIMIT) { times.remove(0); kinds.remove(0); }
        times.add(now);
        kinds.add(kind);
    }

    /** Records which screen was in front. Repeats of the same label are ignored. */
    boolean mark(String label, long now) {
        if (label == null) label = "unknown";
        if (!markLabels.isEmpty() && markLabels.get(markLabels.size() - 1).equals(label)) return false;
        if (markTimes.size() >= 256) { markTimes.remove(0); markLabels.remove(0); }
        markTimes.add(now);
        markLabels.add(label);
        return true;
    }

    int events() { return times.size(); }

    /** Completed link-up to link-down cycles that ended before the given time with no app socket open. */
    int externalCycles(long before) {
        int cycles = 0;
        boolean up = false, socket = false;
        for (int i = 0; i < times.size() && times.get(i) < before; i++) {
            Kind kind = kinds.get(i);
            if (kind == Kind.ACL_UP) { up = true; socket = false; }
            else if (kind == Kind.SOCKET_OPEN) socket = true;
            else if (kind == Kind.ACL_DOWN) {
                if (up && !socket) cycles++;
                up = false;
            }
        }
        return cycles;
    }

    static final class Summary {
        final long from, to;
        int linkUps, linkDowns, uuids, audio, handsFree, connected, profileOther;
        final List<Long> gaps = new ArrayList<>();
        final List<Long> tails = new ArrayList<>();
        final List<String> screens = new ArrayList<>();

        Summary(long from, long to) { this.from = from; this.to = to; }

        boolean quiet() { return linkUps + linkDowns + uuids + audio + handsFree + connected + profileOther == 0; }
        int cycles() { return Math.max(linkUps, Math.max(audio, handsFree)); }

        String pattern() {
            if (audio > 0 && handsFree > 0) return "hands-free then audio";
            if (audio > 0) return "audio only";
            if (handsFree > 0) return "hands-free only";
            return profileOther + connected > 0 ? "profile notice without start" : "no profile broadcast";
        }

        String verdict() {
            if (quiet()) return "QUIET";
            if (audio + handsFree > 0) return "KIA AUTO-CONNECT ACTIVE";
            if (profileOther + connected > 0) return "PROFILE ACTIVITY WITHOUT START";
            return "LINK ACTIVITY WITHOUT PROFILE BROADCAST";
        }

        String text() {
            long seconds = Math.max(0, to - from + 500) / 1000;
            if (quiet()) return "QUIET | no link or profile activity for " + seconds + " s";
            StringBuilder s = new StringBuilder(verdict()).append(" | ").append(cycles())
                    .append(cycles() == 1 ? " cycle in " : " cycles in ").append(seconds).append(" s");
            if (!gaps.isEmpty()) s.append(String.format(Locale.US, " | median gap %.1f s", median(gaps) / 1000.0));
            s.append(" | ").append(pattern());
            if (!tails.isEmpty()) s.append(" | link dropped ").append(median(tails)).append(" ms after the attempt ended (median)");
            if (connected > 0) s.append(" | a profile reported CONNECTED ").append(connected).append("x");
            return s.toString();
        }
    }

    Summary window(long from, long to) {
        Summary s = new Summary(from, to);
        long previousUp = -1;
        for (int i = 0; i < times.size(); i++) {
            long t = times.get(i);
            if (t < from || t > to) continue;
            Kind kind = kinds.get(i);
            switch (kind) {
                case ACL_UP:
                    s.linkUps++;
                    if (previousUp >= 0) s.gaps.add(t - previousUp);
                    previousUp = t;
                    break;
                case ACL_DOWN:
                    s.linkDowns++;
                    for (int j = i - 1; j >= 0 && t - times.get(j) <= NOTICE_MS; j--) {
                        if (kinds.get(j).profileDown()) { s.tails.add(t - times.get(j)); break; }
                        if (kinds.get(j) == Kind.ACL_DOWN) break;
                    }
                    break;
                case UUID: s.uuids++; break;
                case A2DP_CONNECTING: s.audio++; break;
                case HFP_CONNECTING: s.handsFree++; break;
                case A2DP_CONNECTED: case HFP_CONNECTED: s.connected++; break;
                case A2DP_DOWN: case HFP_DOWN: case PROFILE_DISCONNECTING: case PROFILE_UNKNOWN:
                    s.profileOther++; break;
                default: break;
            }
        }
        // Break the window down by the screen that was in front, when that was sampled.
        if (markTimes.isEmpty() || markTimes.get(0) > from) segment(s, "not sampled", from, markTimes.isEmpty() ? to : Math.min(to, markTimes.get(0)));
        for (int i = 0; i < markTimes.size(); i++) {
            long start = Math.max(from, markTimes.get(i));
            long end = i + 1 < markTimes.size() ? Math.min(to, markTimes.get(i + 1)) : to;
            segment(s, markLabels.get(i), start, end);
        }
        return s;
    }

    private void segment(Summary s, String label, long start, long end) {
        if (end <= start) return;
        int ups = 0, attempts = 0;
        for (int i = 0; i < times.size(); i++) {
            long t = times.get(i);
            if (t < start || t >= end) continue;
            if (kinds.get(i) == Kind.ACL_UP) ups++;
            else if (kinds.get(i).attempt()) attempts++;
        }
        s.screens.add(label + " | " + ((end - start + 500) / 1000) + " s | " + ups + " link-ups | " + attempts + " profile attempts");
    }

    /**
     * Relates a lost stream or failed open to the selected adapter's recent link activity.
     * The first token is stable for tools. The remainder is the supporting timing.
     */
    String classify(long failAt, boolean local, boolean opening) {
        if (local) return "LOCAL | The app closed the socket (stop, time limit or reply timeout)";
        long profileDown = -1, profileAny = -1, uuid = -1, notice = -1;
        Kind downKind = null;
        for (int i = 0; i < times.size(); i++) {
            long t = times.get(i);
            Kind kind = kinds.get(i);
            if (t <= failAt) {
                if (kind.profileDown()) { profileDown = t; downKind = kind; }
                if (kind.profile()) profileAny = t;
                if (kind == Kind.UUID) uuid = t;
            }
            if (kind == Kind.ACL_DOWN && t >= failAt - 50 && t <= failAt + NOTICE_MS && notice < 0) notice = t;
        }
        String link = notice < 0 ? "no link-down notice observed"
                : "link-down notice " + Math.abs(notice - failAt) + (notice < failAt ? " ms before" : " ms after");
        String services = uuid >= 0 && failAt - uuid <= NEARBY_MS ? " | UUID broadcast " + (failAt - uuid) + " ms before" : "";
        if (profileDown >= 0 && failAt - profileDown <= TEARDOWN_MS) {
            String profile = downKind == Kind.A2DP_DOWN ? "audio" : "hands-free";
            return (opening ? "KIA_TEARDOWN_DURING_OPEN" : "KIA_AUTOCONNECT_TEARDOWN") + " | Kia " + profile
                    + " attempt ended " + Math.max(0, failAt - profileDown) + " ms before the loss | " + link + services;
        }
        if (profileAny >= 0 && failAt - profileAny <= NEARBY_MS)
            return "PROFILE_ATTEMPT_NEARBY | last Kia profile event " + Math.max(0, failAt - profileAny)
                    + " ms before the loss | " + link + services;
        if (notice >= 0)
            return "LINK_DOWN_WITHOUT_PROFILE_ACTIVITY | no Kia profile broadcast in the prior "
                    + NEARBY_MS + " ms | " + link + services;
        return (opening ? "OPEN_FAILED_NO_LINK_EVENT" : "STREAM_ENDED_NO_LINK_EVENT")
                + " | no profile broadcast in the prior " + NEARBY_MS + " ms | " + link + services;
    }

    static long median(List<Long> values) {
        long[] sorted = new long[values.size()];
        for (int i = 0; i < sorted.length; i++) sorted[i] = values.get(i);
        Arrays.sort(sorted);
        int middle = sorted.length / 2;
        return sorted.length == 0 ? 0 : sorted.length % 2 == 1 ? sorted[middle] : (sorted[middle - 1] + sorted[middle]) / 2;
    }
}
