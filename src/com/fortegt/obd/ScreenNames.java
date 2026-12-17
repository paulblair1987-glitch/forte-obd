package com.fortegt.obd;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;

/** Pure name rules for the factory screen finder. No Android classes, so the rules are testable on a PC. */
final class ScreenNames {
    /** Factory packages that can hold the Kia Bluetooth and Device Connections screens on a Gen5W. */
    static final String[] PACKAGES = {
        "com.android.btsettings", "com.android.settings", "com.android.settingscommon", "com.hkmc.bluetooth"
    };
    private static final String[] RELEVANT = {"bluetooth", "deviceconnection", "connectivity", "phoneprojection", "btsetting"};
    /**
     * Whole CamelCase words that suggest a screen starts pairing or discovery, asks a question,
     * or changes or removes something. Such screens are listed but never offered for opening.
     */
    private static final Set<String> RISKY = new HashSet<>(Arrays.asList(
        "delete", "remove", "reset", "factory", "init", "initialize", "pair", "pairing", "add", "new",
        "search", "scan", "discover", "discovery", "update", "upgrade", "format", "wipe", "erase", "clear",
        "dialog", "popup", "permission", "request", "receiver", "confirm", "passkey", "pin"));

    private ScreenNames() { }

    static boolean dedicated(String packageName) {
        return "com.android.btsettings".equals(packageName) || "com.hkmc.bluetooth".equals(packageName);
    }

    /** True for an activity worth listing in a Bluetooth report. */
    static boolean relevant(String packageName, String className) {
        if (className == null) return false;
        if (dedicated(packageName)) return true;
        String name = className.toLowerCase(Locale.US);
        for (String word : RELEVANT) if (name.contains(word)) return true;
        return false;
    }

    /** Splits a simple class name such as BluetoothPairingDialog or BTSettings into lower-case words. */
    static String[] words(String className) {
        String simple = simple(className);
        if (simple.isEmpty()) return new String[0];
        String[] parts = simple.split("(?<=[a-z0-9])(?=[A-Z])|(?<=[A-Z])(?=[A-Z][a-z])|[_$]+");
        for (int i = 0; i < parts.length; i++) parts[i] = parts[i].toLowerCase(Locale.US);
        return parts;
    }

    /**
     * True when a screen must not be offered. That covers names that suggest an action and names
     * too short or obfuscated to judge. Unknown is treated as risky.
     */
    static boolean risky(String className) {
        String simple = simple(className);
        if (simple.length() < 6 || !Character.isUpperCase(simple.charAt(0))) return true;
        for (String word : words(className)) if (RISKY.contains(word)) return true;
        return false;
    }

    static String simple(String className) {
        if (className == null) return "";
        int dot = className.lastIndexOf('.');
        return dot < 0 ? className : className.substring(dot + 1);
    }

    /** Factory screens only. Anything else is rejected before a launch is even offered. */
    static boolean factory(String packageName) {
        for (String known : PACKAGES) if (known.equals(packageName)) return true;
        return false;
    }
}
