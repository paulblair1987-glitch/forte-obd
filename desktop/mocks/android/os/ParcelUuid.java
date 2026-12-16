package android.os;
import java.util.UUID;
public final class ParcelUuid implements Parcelable {
    private final UUID id;
    public ParcelUuid(UUID id) { this.id = id; }
    public UUID getUuid() { return id; }
}
