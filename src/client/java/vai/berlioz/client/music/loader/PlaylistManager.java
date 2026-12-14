package vai.berlioz.client.music.loader;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonSyntaxException;
import com.google.gson.reflect.TypeToken;
import java.io.IOException;
import java.lang.reflect.Type;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Owner of the single live (current) {@link Playlist}, persisted to {@code <config>/berlioz/playlist.json}.
 *
 * <p>The file is loaded lazily on first access, and re-saved on the client thread after every change of the
 * playlist.
 */
public final class PlaylistManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/Playlist");
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final Type ENTRY_LIST = new TypeToken<List<Entry>>() {}.getType();

    private static final Playlist PLAYLIST = new Playlist();
    private static boolean loaded = false;

    private PlaylistManager() {}

    /** On-disk JSON shape of one track; {@code duration} is in seconds, {@code alias} may be null. */
    private static final class Entry {
        String url;
        String name;
        float duration;
        String alias;
    }

    /**
     * Returns the shared playlist, loading it from disk on the first call and hooking auto-save.
     * Auto-save is scheduled on the Minecraft client thread whenever the playlist changes.
     */
    public static synchronized Playlist getInstance() {
        if (!loaded) {
            loaded = true;
            load();
            PLAYLIST.setOnChanged(() -> Minecraft.getInstance().execute(PlaylistManager::save));
        }
        return PLAYLIST;
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("berlioz").resolve("playlist.json");
    }

    /** Fills {@link #PLAYLIST} from the file; a missing or malformed file is ignored (logged if malformed). */
    private static void load() {
        Path path = file();
        if (!Files.exists(path)) return;
        try {
            List<Entry> entries = GSON.fromJson(
                    Files.readString(path, StandardCharsets.UTF_8), ENTRY_LIST);
            if (entries == null) return;
            for (Entry e : entries) {
                if (e != null && e.url != null) {
                    PLAYLIST.addResolved(e.url, e.name != null ? e.name : e.url, e.duration, e.alias);
                }
            }
            LOGGER.info("Loaded {} playlist track(s).", PLAYLIST.size());
        } catch (IOException | JsonSyntaxException ex) {
            LOGGER.warn("Failed to load playlist: {}", ex.toString());
        }
    }

    /** Writes the whole playlist to the file, replacing its previous contents. Failures are only logged. */
    private static synchronized void save() {
        List<Entry> entries = new ArrayList<>(PLAYLIST.size());
        for (int i = 0; i < PLAYLIST.size(); i++) {
            Playlist.Music m = PLAYLIST.get(i);
            if (m == null) continue;
            Entry e = new Entry();
            e.url = m.url();
            e.name = m.originalName();
            e.duration = m.duration();
            e.alias = m.alias();
            entries.add(e);
        }
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(entries, ENTRY_LIST), StandardCharsets.UTF_8);
        } catch (IOException ex) {
            LOGGER.warn("Failed to save playlist: {}", ex.toString());
        }
    }
}
