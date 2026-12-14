package vai.berlioz.client.music.loader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;

/**
 * Ordered, mutable list of {@link Music} entries. Every mutation fires the change callback.
 * Not thread-safe; only the metadata fields of {@link Music} are volatile.
 */
public class Playlist {

    /**
     * One playlist entry: URL, resolved title, duration and optional user alias.
     * Instances are created only through {@link Playlist}.
     */
    public static final class Music {
        private final String url;
        /** Title resolved from metadata; starts as a name derived from the URL. */
        private volatile String name;
        /** Duration in seconds, 0 until resolved. */
        private volatile float duration;
        /** User-defined display name, "" when unset. */
        private volatile String alias = "";

        /** Creates an unresolved entry and starts async metadata resolution; {@code onResolved} runs after it. */
        private Music(String url, Runnable onResolved) {
            this.url = url;
            this.name = OpenALStreamPlayer.nameFromUrl(url);
            this.duration = 0f;
            MusicMetadata.resolve(url, meta -> {
                this.name = meta.name();
                this.duration = meta.duration();
                onResolved.run();
            });
        }

        /** Creates an entry with already known metadata. */
        private Music(String url, String name, float duration) {
            this.url = url;
            this.name = name;
            this.duration = duration;
        }

        /** Returns the resolved title, ignoring the alias. */
        public String originalName() {
            return name;
        }

        public String alias() {
            return alias;
        }

        public boolean hasAlias() {
            return !alias.isEmpty();
        }

        public String url() {
            return url;
        }

        /** Returns the alias if set, otherwise the resolved title. */
        public String name() {
            return alias.isEmpty() ? name : alias;
        }

        /** Returns the duration in seconds, 0 if not resolved yet. */
        public float duration() {
            return duration;
        }
    }

    private final List<Music> content = new ArrayList<>();
    private Runnable onChanged = () -> { };

    /** Sets the callback fired after each mutation; null resets it to a no-op. */
    public void setOnChanged(Runnable onChanged) {
        this.onChanged = (onChanged != null) ? onChanged : () -> { };
    }

    public void addMusic(String url) {
        addMusic(url, "");
    }

    /** Appends a URL and starts async metadata resolution; the change callback fires again once resolved. */
    public void addMusic(String url, String alias) {
        Music m = new Music(url, this::notifyChanged);
        m.alias = Playlist.cleanAlias(alias);
        content.add(m);
        notifyChanged();
    }

    public void addResolved(String url, String name, float duration) {
        addResolved(url, name, duration, "");
    }

    /** Appends an entry with known metadata, without any resolution. Duration is in seconds. */
    public void addResolved(String url, String name, float duration, String alias) {
        Music m = new Music(url, name, duration);
        m.alias = Playlist.cleanAlias(alias);
        content.add(m);
        notifyChanged();
    }

    /** Appends copies (url, name, duration, alias) of at most {@code limit} first entries of {@code other}. */
    public void addCopies(Playlist other, int limit) {
        int n = Math.min(other.size(), Math.max(0, limit));
        for (int i = 0; i < n; i++) {
            Music src = other.get(i);
            Music m = new Music(src.url, src.name, src.duration);
            m.alias = src.alias;
            content.add(m);
        }
        notifyChanged();
    }

    /** Sets the alias of the entry at {@code index} (stripped, null becomes ""); ignored if out of range. */
    public void setAlias(int index, String alias) {
        if (index < 0 || index >= content.size()) return;
        content.get(index).alias = Playlist.cleanAlias(alias);
        notifyChanged();
    }

    private static String cleanAlias(String alias) {
        return alias == null ? "" : alias.strip();
    }

    /** Appends all imported entries with their known title and duration, firing a single change. */
    public void addResolvedAll(List<PlaylistImporter.Entry> entries) {
        for (PlaylistImporter.Entry e : entries) {
            content.add(new Music(e.url(), e.title(), e.duration()));
        }
        notifyChanged();
    }

    public void clear() {
        if (content.isEmpty()) return;
        content.clear();
        notifyChanged();
    }

    public void removeMusic(int index) {
        if (index >= 0 && index < content.size()) {
            content.remove(index);
            notifyChanged();
        }
    }

    /** Moves the entry one position toward the start; ignored for index 0 or out of range. */
    public void upMusic(int index) {
        if (index > 0 && index < content.size()) {
            Collections.swap(content, index, index - 1);
            notifyChanged();
        }
    }

    /** Moves the entry one position toward the end; ignored for the last index or out of range. */
    public void downMusic(int index) {
        if (index >= 0 && index < content.size() - 1) {
            Collections.swap(content, index, index + 1);
            notifyChanged();
        }
    }

    /** Returns the index of {@code music} by identity, or -1. */
    public int indexOf(Music music) {
        for (int i = 0; i < content.size(); i++) {
            if (content.get(i) == music) return i;
        }
        return -1;
    }

    public int size() {
        return content.size();
    }

    public boolean isEmpty() {
        return content.isEmpty();
    }

    /** Returns the entry at {@code index}, or null if out of range. */
    public Music get(int index) {
        return (index >= 0 && index < content.size()) ? content.get(index) : null;
    }

    private void notifyChanged() {
        this.onChanged.run();
    }
}
