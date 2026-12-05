package vai.berlioz.client.music.loader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

public final class SavedPlaylists {
    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/SavedPlaylists");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ENTRY_LIST = new TypeToken<List<Entry>>() { }.getType();
    private static final String EXT = ".json";

    private static final class Entry {
        String url;
        String name;
        float duration;
        String alias;
    }

    public static final class Info {
        private final String name;
        private final int trackCount;

        Info(String name, int trackCount) {
            this.name = name;
            this.trackCount = trackCount;
        }

        public String name() {
            return name;
        }

        public int trackCount() {
            return trackCount;
        }
    }

    private SavedPlaylists() {}

    public static List<Info> list() {
        List<Info> out = new ArrayList<>();
        Path dir = dir();
        if (!Files.isDirectory(dir)) return out;
        try (Stream<Path> files = Files.list(dir)) {
            for (Path p : (Iterable<Path>) files::iterator) {
                String file = p.getFileName().toString();
                if (!file.endsWith(EXT)) continue;
                String name = SavedPlaylists.decode(file.substring(0, file.length() - EXT.length()));
                if (name == null) continue;
                List<Entry> entries = read(p);
                out.add(new Info(name, entries != null ? entries.size() : 0));
            }
        } catch (IOException e) {
            LOGGER.warn("Failed to list saved playlists: {}", e.toString());
        }
        out.sort((a, b) -> a.name().compareToIgnoreCase(b.name()));
        return out;
    }

    public static boolean exists(String name) {
        return Files.exists(file(name));
    }

    public static Playlist load(String name) {
        Playlist playlist = new Playlist();
        List<Entry> entries = read(file(name));
        if (entries == null) return playlist;
        for (Entry e : entries) {
            if (e != null && e.url != null) {
                playlist.addResolved(e.url, e.name != null ? e.name : e.url, e.duration, e.alias);
            }
        }
        return playlist;
    }

    public static void save(String name, Playlist playlist) {
        List<Entry> entries = new ArrayList<>(playlist.size());
        for (int i = 0; i < playlist.size(); i++) {
            Playlist.Music m = playlist.get(i);
            if (m == null) continue;
            Entry e = new Entry();
            e.url = m.url();
            e.name = m.originalName();
            e.duration = m.duration();
            e.alias = m.alias();
            entries.add(e);
        }
        try {
            Files.createDirectories(dir());
            Files.writeString(file(name), GSON.toJson(entries, ENTRY_LIST), StandardCharsets.UTF_8);
        } catch (IOException e) {
            LOGGER.warn("Failed to save playlist {}: {}", name, e.toString());
        }
    }

    public static void delete(String name) {
        try {
            Files.deleteIfExists(file(name));
        } catch (IOException e) {
            LOGGER.warn("Failed to delete playlist {}: {}", name, e.toString());
        }
    }

    public static boolean rename(String from, String to) {
        if (exists(to)) return false;
        try {
            Files.move(file(from), file(to));
            return true;
        } catch (IOException e) {
            LOGGER.warn("Failed to rename playlist {} to {}: {}", from, to, e.toString());
            return false;
        }
    }

    public static boolean duplicate(String from, String to) {
        if (exists(to)) return false;
        save(to, load(from));
        return true;
    }

    private static List<Entry> read(Path p) {
        if (!Files.exists(p)) return null;
        try {
            return GSON.fromJson(Files.readString(p, StandardCharsets.UTF_8), ENTRY_LIST);
        } catch (IOException | JsonSyntaxException e) {
            LOGGER.warn("Failed to read playlist {}: {}", p.getFileName(), e.toString());
            return null;
        }
    }

    private static Path dir() {
        return FabricLoader.getInstance().getConfigDir().resolve("berlioz").resolve("playlists");
    }

    private static Path file(String name) {
        return dir().resolve(SavedPlaylists.encode(name) + EXT);
    }

    private static String encode(String name) {
        StringBuilder sb = new StringBuilder();
        for (byte b : name.getBytes(StandardCharsets.UTF_8)) {
            int c = b & 0xff;
            boolean keep = (c >= 'a' && c <= 'z') || (c >= '0' && c <= '9') || c == ' ' || c == '-' || c == '_';
            if (keep) {
                sb.append((char) c);
            } else {
                sb.append('%').append(String.format(Locale.ROOT, "%02x", c));
            }
        }
        return sb.toString();
    }

    private static String decode(String file) {
        ByteArrayOutputStream bytes = new ByteArrayOutputStream();
        for (int i = 0; i < file.length(); i++) {
            char c = file.charAt(i);
            if (c == '%') {
                if (i + 2 >= file.length()) return null;
                try {
                    bytes.write(Integer.parseInt(file.substring(i + 1, i + 3), 16));
                } catch (NumberFormatException e) {
                    return null;
                }
                i += 2;
            } else {
                bytes.write(c);
            }
        }
        return bytes.toString(StandardCharsets.UTF_8);
    }
}
