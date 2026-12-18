package com.fortegt.obd;

/** Decisions are made only for events from the selected, bonded radio. */
final class AutoStartPolicy {
    static final String GT="forte_gt", OTHER="standard_obd";
    static boolean allowDct(String vehicle,boolean confirmed,boolean requested){
        return GT.equals(vehicle) && confirmed && requested;
    }
    static boolean isLx(String name){
        return name!=null&&name.toUpperCase(java.util.Locale.US).contains("OBDLINK LX");
    }
    static int attempts(boolean automatic){return automatic?4:3;}
    static int delay(int retry){return retry==1?750:retry==2?1600:3200;}
    static boolean eligible(boolean armed, boolean busy, boolean bonded, String radio,
                            String event, String scanner, long now, long last) {
        if(!armed||busy||!bonded||radio==null||scanner==null||radio.isEmpty()||!radio.equals(event)
            ||scanner.isEmpty()||scanner.equals(radio))return false;
        return last<0||now<last||now-last>=90000;
    }
}
