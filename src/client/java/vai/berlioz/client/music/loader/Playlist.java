package vai.berlioz.client.music.loader;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;


public class Playlist {

    public static final class Music {
        private final String url;
        private volatile String name;
        private volatile float duration;
        private volatile String alias = "";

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

        private Music(String url, String name, float duration) {
            this.url = url;
            this.name = name;
            this.duration = duration;
        }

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

        public String name() {
            return alias.isEmpty() ? name : alias;
        }

        public float duration() {
            return duration;
        }
    }

    private final List<Music> content = new ArrayList<>();
    private Runnable onChanged = () -> { };

    public void setOnChanged(Runnable onChanged) {
        this.onChanged = (onChanged != null) ? onChanged : () -> { };
    }

    public void addMusic(String url) {
        addMusic(url, "");
    }

    public void addMusic(String url, String alias) {
        Music m = new Music(url, this::notifyChanged);
        m.alias = Playlist.cleanAlias(alias);
        content.add(m);
        notifyChanged();
    }

    public void addResolved(String url, String name, float duration) {
        addResolved(url, name, duration, "");
    }

    public void addResolved(String url, String name, float duration, String alias) {
        Music m = new Music(url, name, duration);
        m.alias = Playlist.cleanAlias(alias);
        content.add(m);
        notifyChanged();
    }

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

    public void setAlias(int index, String alias) {
        if (index < 0 || index >= content.size()) return;
        content.get(index).alias = Playlist.cleanAlias(alias);
        notifyChanged();
    }

    private static String cleanAlias(String alias) {
        return alias == null ? "" : alias.strip();
    }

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

    public void upMusic(int index) {
        if (index > 0 && index < content.size()) {
            Collections.swap(content, index, index - 1);
            notifyChanged();
        }
    }

    public void downMusic(int index) {
        if (index >= 0 && index < content.size() - 1) {
            Collections.swap(content, index, index + 1);
            notifyChanged();
        }
    }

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

    public Music get(int index) {
        return (index >= 0 && index < content.size()) ? content.get(index) : null;
    }

    private void notifyChanged() {
        this.onChanged.run();
    }
}
