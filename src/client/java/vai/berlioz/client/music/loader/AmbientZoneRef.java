package vai.berlioz.client.music.loader;

import java.util.UUID;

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
