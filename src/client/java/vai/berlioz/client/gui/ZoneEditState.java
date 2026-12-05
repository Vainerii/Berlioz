package vai.berlioz.client.gui;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import vai.berlioz.client.music.loader.AmbientZoneData;
import vai.berlioz.client.music.loader.Playlist;


final class ZoneEditState {
    boolean editing = false;
    UUID editId = null;
    Playlist working = new Playlist();
    String name = "";
    final String[] pos1 = {"", "", ""};
    final String[] pos2 = {"", "", ""};

    private String origName = "";
    private String[] origPos1 = {"", "", ""};
    private String[] origPos2 = {"", "", ""};
    private List<String> origUrls = List.of();
    private List<String> origAliases = List.of();

    void startNew() {
        this.editing = true;
        this.editId = null;
        this.working = new Playlist();
        this.name = "";
        Arrays.fill(this.pos1, "");
        Arrays.fill(this.pos2, "");
        snapshot();
    }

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

    boolean isDirty() {
        return this.editing && (!this.name.equals(this.origName)
                || !Arrays.equals(this.pos1, this.origPos1) || !Arrays.equals(this.pos2, this.origPos2)
                || !urls().equals(this.origUrls) || !aliases().equals(this.origAliases));
    }

    boolean hasName() {
        return !this.name.strip().isEmpty();
    }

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

    String displayName() {
        return hasName() ? this.name.strip() : "?";
    }

    List<String> urls() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < this.working.size(); i++) {
            Playlist.Music m = this.working.get(i);
            if (m != null) out.add(m.url());
        }
        return out;
    }

    List<String> aliases() {
        List<String> out = new ArrayList<>();
        for (int i = 0; i < this.working.size(); i++) {
            Playlist.Music m = this.working.get(i);
            if (m != null) out.add(m.alias());
        }
        return out;
    }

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

    private static Integer parse(String s) {
        try {
            return Integer.parseInt(s.strip());
        } catch (NumberFormatException e) {
            return null;
        }
    }
}
