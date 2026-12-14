package vai.berlioz.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import vai.berlioz.client.music.loader.AmbientZoneData;
import vai.berlioz.client.music.loader.Playlist;


/**
 * Mutable state of the ambient zone editor shown by {@link MusicAmbientWidget}.
 * <p>
 * Holds the zone being created or edited as raw text (name, corner fields) and a working playlist, plus a snapshot
 * taken when editing starts so unsaved changes can be detected. Lives in the screen, so it survives the widget being
 * rebuilt. Accessed from the client render thread only.
 */
final class ZoneEditState {
    /** Whether a zone is currently being created or edited. */
    boolean editing = false;
    /** Id of the zone being edited, or null when creating a new one. */
    UUID editId = null;
    /** Playlist being edited; replaced by a fresh instance on each start. */
    Playlist working = new Playlist();
    /** Raw text of the name field (not stripped). */
    String name = "";
    /** Raw text of the x, y, z fields of the first corner; may be empty or not a valid integer. */
    final String[] pos1 = {"", "", ""};
    /** Raw text of the x, y, z fields of the second corner; same format as {@link #pos1}. */
    final String[] pos2 = {"", "", ""};

    private String origName = "";
    private String[] origPos1 = {"", "", ""};
    private String[] origPos2 = {"", "", ""};
    private List<String> origUrls = List.of();
    private List<String> origAliases = List.of();

    /** Starts editing a blank new zone (no id, empty fields and playlist). */
    void startNew() {
        this.editing = true;
        this.editId = null;
        this.working = new Playlist();
        this.name = "";
        Arrays.fill(this.pos1, "");
        Arrays.fill(this.pos2, "");
        snapshot();
    }

    /** Starts editing an existing zone: copies its name, corners and playlist into this state. */
    void startEdit(AmbientZoneData zone) {
        this.editing = true;
        this.editId = zone.id();
        this.working = new Playlist();
        for (int i = 0; i < zone.urls().size(); i++) {
            this.working.addMusic(zone.urls().get(i), zone.aliases().get(i));
        }
        this.name = zone.name();
        set(this.pos1, zone.x1(), zone.y1(), zone.z1());
        set(this.pos2, zone.x2(), zone.y2(), zone.z2());
        snapshot();
    }

    void stop() {
        this.editing = false;
    }

    /** Returns true while editing if name, corners or playlist (urls and aliases) differ from the snapshot. */
    boolean isDirty() {
        return this.editing && (!this.name.equals(this.origName)
                || !Arrays.equals(this.pos1, this.origPos1) || !Arrays.equals(this.pos2, this.origPos2)
                || !urls().equals(this.origUrls) || !aliases().equals(this.origAliases));
    }

    boolean hasName() {
        return !this.name.strip().isEmpty();
    }

    /** Returns true if all six corner fields parse as integers. */
    boolean cornersComplete() {
        for (int i = 0; i < 3; i++) {
            if (ZoneEditState.parse(this.pos1[i]) == null || ZoneEditState.parse(this.pos2[i]) == null) {
                return false;
            }
        }
        return true;
    }

    boolean canSave() {
        return this.editing && hasName() && cornersComplete();
    }

    /** Returns the stripped name, or "?" when it is blank. */
    String displayName() {
        return hasName() ? this.name.strip() : "?";
    }

    /** Returns the urls of the working playlist, skipping null entries. */
    List<String> urls() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < this.working.size(); i++) {
            Playlist.Music m = this.working.get(i);
            if (m != null) out.add(m.url());
        }
        return out;
    }

    /** Returns the aliases of the working playlist, skipping null entries (same order as {@link #urls()}). */
    List<String> aliases() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < this.working.size(); i++) {
            Playlist.Music m = this.working.get(i);
            if (m != null) out.add(m.alias());
        }
        return out;
    }

    /**
     * Builds the zone to send from the current fields. The id is null for a new zone.
     * Must only be called when {@link #canSave()} is true: unparsable corners would be unboxed as null.
     */
    AmbientZoneData toZone() {
        return new AmbientZoneData(this.editId, this.name.strip(),
                ZoneEditState.parse(this.pos1[0]), ZoneEditState.parse(this.pos1[1]), ZoneEditState.parse(this.pos1[2]),
                ZoneEditState.parse(this.pos2[0]), ZoneEditState.parse(this.pos2[1]), ZoneEditState.parse(this.pos2[2]),
                urls(), aliases());
    }

    private void snapshot() {
        this.origName = this.name;
        this.origPos1 = this.pos1.clone();
        this.origPos2 = this.pos2.clone();
        this.origUrls = urls();
        this.origAliases = aliases();
    }

    private static void set(String[] pos, int x, int y, int z) {
        pos[0] = Integer.toString(x);
        pos[1] = Integer.toString(y);
        pos[2] = Integer.toString(z);
    }

    /** Parses a stripped integer, or returns null if invalid. */
    private static Integer parse(String s) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
