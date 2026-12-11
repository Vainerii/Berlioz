package vai.berlioz.client.music.loader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonParseException;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SavedPlaylists {
    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/SavedPlaylists");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final String EXT = ".json";
    private static final String FOLDER_META = "folder.json";

    private static final class Stored {
        String name;
        List<Entry> tracks;
    }

    private static final class Entry {
        String url;
        String name;
        float duration;
        String alias;
    }

    private static final class FolderMeta {
        String name;
    }

    public static final class Item {
        private final Path path;
        private final String name;
        private final boolean folder;
        private final int count;
        private final int subFolders;

        Item(Path path, String name, boolean folder, int count, int subFolders) {
            this.path = path;
            this.name = name;
            this.folder = folder;
            this.count = count;
            this.subFolders = subFolders;
        }

        public String name() {
            return name;
        }

        public boolean isFolder() {
            return folder;
        }

        public int count() {
            return count;
        }

        public int subFolders() {
            return subFolders;
        }

        @Override
        public boolean equals(Object o) {
            return o instanceof Item other && other.path.equals(this.path);
        }

        @Override
        public int hashCode() {
            return this.path.hashCode();
        }
    }

    private SavedPlaylists() {}

    public static Item root() {
        return new Item(SavedPlaylists.dir(), "", true, 0, 0);
    }

    public static List<Item> children(Item folder) {
        List<Item> folders = new ArrayList<>();
        List<Item> playlists = new ArrayList<>();
        for (Path p : SavedPlaylists.list(folder.path)) {
            if (Files.isDirectory(p)) {
                FolderMeta meta = SavedPlaylists.readMeta(p);
                if (meta != null) {
                    int[] n = SavedPlaylists.countChildren(p);
                    folders.add(new Item(p, meta.name, true, n[0], n[1]));
                }
            } else if (p.getFileName().toString().endsWith(EXT) && !p.getFileName().toString().equals(FOLDER_META)) {
                Stored stored = SavedPlaylists.read(p);
                if (stored != null) playlists.add(new Item(p, stored.name, false, stored.tracks.size(), 0));
            }
        }
        Comparator<Item> byName = (a, b) -> a.name.compareToIgnoreCase(b.name);
        folders.sort(byName);
        playlists.sort(byName);
        folders.addAll(playlists);
        return folders;
    }

    public static boolean nameTaken(Item folder, String name, Item except) {
        for (Item child : SavedPlaylists.children(folder)) {
            if (child.name.equalsIgnoreCase(name) && !child.equals(except)) return true;
        }
        return false;
    }

    public static Item createPlaylist(Item folder, String name, Playlist playlist) {
        Path p = folder.path.resolve(UUID.randomUUID() + EXT);
        SavedPlaylists.write(p, SavedPlaylists.toStored(name, playlist));
        return new Item(p, name, false, playlist.size(), 0);
    }

    public static Item createFolder(Item folder, String name) {
        Path p = folder.path.resolve(UUID.randomUUID().toString());
        FolderMeta meta = new FolderMeta();
        meta.name = name;
        SavedPlaylists.writeJson(p.resolve(FOLDER_META), meta, name);
        return new Item(p, name, true, 0, 0);
    }

    public static Playlist load(Item item) {
        Playlist playlist = new Playlist();
        Stored stored = SavedPlaylists.read(item.path);
        if (stored == null) return playlist;
        for (Entry e : stored.tracks) {
            if (e != null && e.url != null) {
                playlist.addResolved(e.url, e.name != null ? e.name : e.url, e.duration, e.alias);
            }
        }
        return playlist;
    }

    public static void save(Item item, Playlist playlist) {
        SavedPlaylists.write(item.path, SavedPlaylists.toStored(item.name, playlist));
    }

    public static boolean rename(Item item, String name) {
        if (item.folder) {
            FolderMeta meta = SavedPlaylists.readMeta(item.path);
            if (meta == null) return false;
            meta.name = name;
            return SavedPlaylists.writeJson(item.path.resolve(FOLDER_META), meta, name);
        }
        Stored stored = SavedPlaylists.read(item.path);
        if (stored == null) return false;
        stored.name = name;
        return SavedPlaylists.write(item.path, stored);
    }

    public static Item duplicate(Item playlist, String name) {
        Item folder = new Item(playlist.path.getParent(), "", true, 0, 0);
        return SavedPlaylists.createPlaylist(folder, name, SavedPlaylists.load(playlist));
    }

    public static boolean isInside(Item folder, Item target) {
        return target.path.toAbsolutePath().normalize().startsWith(folder.path.toAbsolutePath().normalize());
    }

    public static boolean move(Item item, Item target) {
        try {
            Files.move(item.path, target.path.resolve(item.path.getFileName()));
            return true;
        } catch (IOException e) {
            LOGGER.warn("Failed to move {}: {}", item.name, e.toString());
            return false;
        }
    }

    public static void delete(Item item) {
        if (!Files.exists(item.path)) return;
        try (Stream<Path> walk = Files.walk(item.path)) {
            for (Path p : walk.sorted(Comparator.reverseOrder()).toList()) {
                Files.deleteIfExists(p);
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to delete {}: {}", item.name, e.toString());
        }
    }

    public static Item findInRoot(String name) {
        for (Item child : SavedPlaylists.children(SavedPlaylists.root())) {
            if (!child.folder && child.name.equalsIgnoreCase(name)) return child;
        }
        return null;
    }

    private static Stored toStored(String name, Playlist playlist) {
        Stored stored = new Stored();
        stored.name = name;
        stored.tracks = new ArrayList<>(playlist.size());
        for (int i = 0; i < playlist.size(); i++) {
            Playlist.Music m = playlist.get(i);
            if (m == null) continue;
            Entry e = new Entry();
            e.url = m.url();
            e.name = m.originalName();
            e.duration = m.duration();
            e.alias = m.alias();
            stored.tracks.add(e);
        }
        return stored;
    }

    private static int[] countChildren(Path dir) {
        int[] n = {0, 0};
        for (Path p : SavedPlaylists.list(dir)) {
            String file = p.getFileName().toString();
            if (Files.isDirectory(p)) {
                if (Files.exists(p.resolve(FOLDER_META))) n[1]++;
            } else if (file.endsWith(EXT) && !file.equals(FOLDER_META)) {
                n[0]++;
            }
        }
        return n;
    }

    private static List<Path> list(Path dir) {
        List<Path> out = new ArrayList<>();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            files.forEach(out::add);
        } catch (IOException e) {
            LOGGER.warn("Failed to list {}: {}", dir.getFileName(), e.toString());
        }
        return out;
    }

    private static Stored read(Path p) {
        try {
            Stored stored = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), Stored.class);
            if (stored == null || stored.name == null) return null;
            if (stored.tracks == null) stored.tracks = new ArrayList<>();
            return stored;
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("Failed to read playlist {}: {}", p.getFileName(), e.toString());
            return null;
        }
    }

    private static FolderMeta readMeta(Path dir) {
        Path p = dir.resolve(FOLDER_META);
        if (!Files.exists(p)) return null;
        try {
            FolderMeta meta = GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), FolderMeta.class);
            return meta != null && meta.name != null ? meta : null;
        } catch (IOException | JsonParseException e) {
            LOGGER.warn("Failed to read folder {}: {}", dir.getFileName(), e.toString());
            return null;
        }
    }

    private static boolean write(Path p, Stored stored) {
        return SavedPlaylists.writeJson(p, stored, stored.name);
    }

    private static boolean writeJson(Path p, Object value, String name) {
        try {
            Files.createDirectories(p.getParent());
            Files.writeString(p, GSON.toJson(value), StandardCharsets.UTF_8);
            return true;
        } catch (IOException e) {
            LOGGER.warn("Failed to save {}: {}", name, e.toString());
            return false;
        }
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("berlioz").resolve("playlists");
    }
}
