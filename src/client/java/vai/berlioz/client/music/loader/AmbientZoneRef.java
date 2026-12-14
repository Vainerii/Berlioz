package vai.berlioz.client.music.loader;

import java.util.UUID;

/** Lightweight reference to an ambient zone: its id and display name, without geometry or playlist. */
public final class AmbientZoneRef {
    private final UUID id;
    private final String name;

    public AmbientZoneRef(UUID id, String name) {
        this.id = id;
        this.name = name;
    }

    public UUID id() {
        return id;
    }

    public String name() {
        return name;
    }
}
