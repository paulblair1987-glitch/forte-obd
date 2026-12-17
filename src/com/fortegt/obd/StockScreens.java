package com.fortegt.obd;

import android.app.ActivityManager;
import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothProfile;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.content.pm.ActivityInfo;
import android.content.pm.FeatureInfo;
import android.content.pm.PackageInfo;
import android.content.pm.PackageManager;
import android.content.pm.ResolveInfo;
import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Read-only look at the factory Bluetooth screens and platform state on the radio.
 * Public Android API 19 calls only. Nothing here changes a setting, calls a vendor method,
 * or opens a screen. Opening one is a separate, explicit user action in the activity.
 */
final class StockScreens {
    static final String BTCM_CLIENT = "com.broadcom.bt.hfdevice.hfbtcm.HfDeviceBTCMManager";

    static final class Entry {
        final String packageName, className, permission;
        final boolean exported, enabled, entry, offered;

        Entry(String packageName, String className, String permission, boolean exported, boolean enabled, boolean entry) {
            this.packageName = packageName;
            this.className = className;
            this.permission = permission;
            this.exported = exported;
            this.enabled = enabled;
            this.entry = entry;
            // Offered only when Android lets any app open it and the name reads as a plain display screen.
            offered = exported && enabled && permission == null && !ScreenNames.risky(className);
        }

        ComponentName component() { return new ComponentName(packageName, className); }
        String simple() { return ScreenNames.simple(className); }
        String label() { return simple() + "   ·   " + packageName + (entry ? "   ·   entry point" : ""); }
        String row() {
            return component().flattenToShortString() + " | exported=" + exported + " | enabled=" + enabled
                    + " | permission=" + (permission == null ? "none" : permission) + " | entry=" + entry + " | offered=" + offered;
        }
    }

    private StockScreens() { }

    /** Lists Bluetooth-related activities in the factory settings packages. Entry points come first. */
    static List<Entry> find(PackageManager pm) {
        List<Entry> first = new ArrayList<>(), rest = new ArrayList<>();
        for (String pkg : ScreenNames.PACKAGES) {
            PackageInfo info;
            try { info = pm.getPackageInfo(pkg, PackageManager.GET_ACTIVITIES); }
            catch (PackageManager.NameNotFoundException | RuntimeException e) { continue; }
            if (info == null || info.activities == null) continue;
            Set<String> mains = new HashSet<>();
            try {
                Intent main = new Intent(Intent.ACTION_MAIN);
                main.setPackage(pkg);
                List<ResolveInfo> found = pm.queryIntentActivities(main, 0);
                if (found != null) for (ResolveInfo r : found) if (r.activityInfo != null) mains.add(r.activityInfo.name);
            } catch (RuntimeException ignored) { }
            boolean appEnabled = info.applicationInfo == null || info.applicationInfo.enabled;
            for (ActivityInfo a : info.activities) {
                if (a == null || !ScreenNames.relevant(pkg, a.name)) continue;
                Entry e = new Entry(pkg, a.name, a.permission, a.exported, a.enabled && appEnabled, mains.contains(a.name));
                (e.entry ? first : rest).add(e);
            }
        }
        first.addAll(rest);
        return first;
    }

    /** Returns the saved screen only if it is still a factory screen this app may open. */
    static ComponentName remembered(List<Entry> found, String saved) {
        ComponentName wanted = saved == null ? null : ComponentName.unflattenFromString(saved);
        if (wanted == null || !ScreenNames.factory(wanted.getPackageName())) return null;
        for (Entry e : found) if (e.offered && e.component().equals(wanted)) return wanted;
        return null;
    }

    static Intent open(ComponentName component) {
        Intent intent = new Intent();
        intent.setComponent(component);
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        return intent;
    }

    /** The activity in front, for parked tests that run behind another screen. Needs GET_TASKS on API 19. */
    @SuppressWarnings("deprecation")
    static String foreground(Context context) {
        try {
            ActivityManager manager = (ActivityManager) context.getSystemService(Context.ACTIVITY_SERVICE);
            List<ActivityManager.RunningTaskInfo> tasks = manager == null ? null : manager.getRunningTasks(1);
            if (tasks == null || tasks.isEmpty() || tasks.get(0).topActivity == null) return "unknown";
            return tasks.get(0).topActivity.flattenToShortString();
        } catch (SecurityException e) {
            return "unavailable (GET_TASKS not granted)";
        } catch (RuntimeException e) {
            return "unavailable (" + e.getClass().getSimpleName() + ")";
        }
    }

    /** Adapter-wide profile states from the public API: 0 disconnected, 1 connecting, 2 connected, 3 disconnecting. */
    static String adapterProfiles(BluetoothAdapter adapter) {
        if (adapter == null) return "No adapter";
        return "HEADSET=" + profileState(adapter, BluetoothProfile.HEADSET) + " A2DP=" + profileState(adapter, BluetoothProfile.A2DP);
    }

    private static String profileState(BluetoothAdapter adapter, int profile) {
        try { return Integer.toString(adapter.getProfileConnectionState(profile)); }
        catch (RuntimeException e) { return e.getClass().getSimpleName(); }
    }

    /** Counts only. No names or addresses. */
    static String bonded(BluetoothAdapter adapter) {
        if (adapter == null) return "No adapter";
        try {
            int lx = 0, a30m = 0, other = 0;
            Set<BluetoothDevice> devices = adapter.getBondedDevices();
            if (devices != null) for (BluetoothDevice device : devices) {
                String family = BluetoothAttempt.family(device);
                if ("OBDLink LX".equals(family)) lx++;
                else if ("A30M".equals(family)) a30m++;
                else other++;
            }
            return (lx + a30m + other) + " bonded | OBDLink LX=" + lx + " A30M=" + a30m + " other=" + other;
        } catch (RuntimeException e) {
            return e.getClass().getSimpleName();
        }
    }

    /** Where Kia's pairing prompt lives. 0.4.4 looked only in com.android.settings. */
    static String pairing(PackageManager pm) {
        try {
            PackageInfo info = pm.getPackageInfo("com.android.btsettings", PackageManager.GET_ACTIVITIES);
            boolean dialog = false;
            if (info.activities != null) for (ActivityInfo a : info.activities)
                if (a != null && a.name != null && a.name.endsWith(".BluetoothPairingDialog")) dialog = true;
            return "com.android.btsettings dialog=" + dialog;
        } catch (PackageManager.NameNotFoundException | RuntimeException e) {
            return "com.android.btsettings not visible";
        }
    }

    /** Hardware features that decide which other adapter types could ever work on this radio. */
    static String features(PackageManager pm) {
        StringBuilder s = new StringBuilder();
        try {
            s.append("BLE=").append(pm.hasSystemFeature("android.hardware.bluetooth_le"))
                    .append(" USB host=").append(pm.hasSystemFeature("android.hardware.usb.host"));
            FeatureInfo[] all = pm.getSystemAvailableFeatures();
            if (all != null) for (FeatureInfo f : all)
                if (f != null && f.name != null && f.name.startsWith("com.hkmc.software.connectivity"))
                    s.append(' ').append(f.name.substring("com.hkmc.software.".length()));
        } catch (RuntimeException e) {
            s.append(' ').append(e.getClass().getSimpleName());
        }
        return s.toString();
    }

    /**
     * Whether a regular app can even see Kia's connection manager client. Names only.
     * No instance is created and no method is called.
     */
    static String vendor(PackageManager pm, ClassLoader loader) {
        StringBuilder s = new StringBuilder("packages:");
        for (String pkg : ScreenNames.PACKAGES) {
            try { s.append(' ').append(pkg).append('=').append(pm.getPackageInfo(pkg, 0).versionName); }
            catch (PackageManager.NameNotFoundException | RuntimeException e) { s.append(' ').append(pkg).append("=absent"); }
        }
        s.append(" | libraries:");
        try {
            String[] libraries = pm.getSystemSharedLibraryNames();
            int shown = 0;
            if (libraries != null) for (String name : libraries)
                if (name != null && (name.contains("broadcom") || name.contains("hkmc") || name.contains("tcc"))) {
                    s.append(' ').append(name);
                    shown++;
                }
            if (shown == 0) s.append(" none matching");
        } catch (RuntimeException e) {
            s.append(' ').append(e.getClass().getSimpleName());
        }
        s.append(" | BTCM client visible to this app: ");
        try {
            Class<?> client = Class.forName(BTCM_CLIENT, false, loader);
            int listed = 0;
            StringBuilder names = new StringBuilder();
            for (Method m : client.getMethods()) {
                if (!Modifier.isPublic(m.getModifiers()) || !m.getName().startsWith("Ibtcm")) continue;
                if (listed++ < 80) names.append(' ').append(m.getName());
            }
            s.append("yes, ").append(listed).append(" public Ibtcm methods (not called):").append(names);
        } catch (ClassNotFoundException | LinkageError | RuntimeException e) {
            s.append("no (").append(e.getClass().getSimpleName()).append(')');
        }
        return s.toString();
    }

    /** Multi-line text for the capability report dialog. */
    static String platform(Context context, BluetoothAdapter adapter) {
        PackageManager pm = context.getPackageManager();
        return "Kia pairing prompt: " + pairing(pm)
                + "\nAdapter profiles: " + adapterProfiles(adapter)
                + "\nPaired devices: " + bonded(adapter)
                + "\nHardware: " + features(pm)
                + "\nKia Bluetooth: " + vendor(pm, context.getClassLoader())
                + "\nIn front now: " + foreground(context);
    }
}
