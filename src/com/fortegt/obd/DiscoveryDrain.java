package com.fortegt.obd;

/** Waits for a quiet interval using the actual discovery state. */
final class DiscoveryDrain {
    enum Result { WAIT, READY, TIMED_OUT }

    private final long deadline;
    private final int settleMs;
    private final boolean cancellationRequested;
    private long quietSince = -1;
    private boolean sawFinished;

    DiscoveryDrain(long now, int settleMs, boolean cancellationRequested) {
        deadline = now + 6000;
        this.settleMs = settleMs;
        this.cancellationRequested = cancellationRequested;
    }

    void discoveryFinished() { sawFinished = true; }
    boolean sawFinished() { return sawFinished; }

    Result check(long now, boolean discovering) {
        if (discovering) quietSince = -1;
        else if (quietSince < 0) quietSince = now;
        int quietMs = cancellationRequested && !sawFinished ? Math.max(1000,settleMs) : settleMs;
        if (!discovering && now - quietSince >= quietMs) return Result.READY;
        return now >= deadline ? Result.TIMED_OUT : Result.WAIT;
    }
}
