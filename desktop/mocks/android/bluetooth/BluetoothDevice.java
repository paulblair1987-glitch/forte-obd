package android.bluetooth;
import java.util.UUID;
import android.os.ParcelUuid;
public class BluetoothDevice {
    public static final int BOND_NONE=10, BOND_BONDING=11, BOND_BONDED=12;
    public static final int DEVICE_TYPE_CLASSIC=1, DEVICE_TYPE_LE=2, DEVICE_TYPE_DUAL=3;
    public UUID expectedService = UUID.fromString("00001101-0000-1000-8000-00805F9B34FB");
    public BluetoothSocket socket;
    public String name = "OBDLink LX";
    public int bond = BOND_NONE, type = DEVICE_TYPE_DUAL, calls, fetches;
    public boolean accept = true, denied;
    public ParcelUuid[] ids;
    public BluetoothSocket createRfcommSocketToServiceRecord(UUID uuid) {
        if (!uuid.equals(expectedService)) throw new AssertionError(uuid);
        if (socket == null) throw new AssertionError("Unexpected serial session");
        return socket;
    }
    public String getName() { return name; }
    public int getType() { return type; }
    public int getBondState() { return bond; }
    public ParcelUuid[] getUuids() { return ids; }
    public boolean createBond() {
        calls++;
        if (denied) throw new SecurityException();
        return accept;
    }
    public boolean fetchUuidsWithSdp() { fetches++; return accept; }
}
