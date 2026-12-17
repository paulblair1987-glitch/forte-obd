package com.fortegt.obd;

/** Allow task transitions around the Kia call activity without holding a session on unrelated screens. */
final class CallHold {
    static final String KIA_CALL = "com.hkmc.bluetooth/com.android.phone.InCallScreen";
    static final long TRANSITION_MS = 1800;
    private long lastCallOrStart;
    private boolean sawCall;

    CallHold(long now) { lastCallOrStart = now; }

    boolean keep(String top, long now) {
        if (KIA_CALL.equals(top)) {
            sawCall = true;
            lastCallOrStart = now;
        }
        return now - lastCallOrStart < TRANSITION_MS;
    }

    boolean confirmed() { return sawCall; }
}
