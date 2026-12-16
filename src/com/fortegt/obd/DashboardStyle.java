package com.fortegt.obd;

final class DashboardStyle {
    static final int HORIZON = 0;
    static final int TRACK = 1;
    static final int OBSIDIAN = 2;
    static final int DEFAULT = HORIZON;

    static int clamp(int style) {
        return style < HORIZON || style > OBSIDIAN ? DEFAULT : style;
    }

    static String name(int style) {
        switch (clamp(style)) {
            case TRACK: return "Track";
            case OBSIDIAN: return "GT Obsidian";
            default: return "Horizon";
        }
    }

    static String description(int style) {
        switch (clamp(style)) {
            case TRACK: return "Minimal performance view with aggressive tach emphasis";
            case OBSIDIAN: return "Dark OEM-plus GT style with red highlights";
            default: return "Synthwave horizon cockpit with neon accents";
        }
    }

    static String shortCode(int style) {
        switch (clamp(style)) {
            case TRACK: return "TRK";
            case OBSIDIAN: return "OBS";
            default: return "HRZ";
        }
    }
}
