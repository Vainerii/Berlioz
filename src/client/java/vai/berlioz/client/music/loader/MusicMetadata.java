package vai.berlioz.client.music.loader;

import java.util.function.Consumer;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Track display metadata: name and duration in seconds.
 */
public final class MusicMetadata {

    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/Metadata");

    private final String name;
    /** Duration in seconds, 0 if unknown. */
    private final float duration;

    public MusicMetadata(String name, float duration) {
        this.name = name;
        this.duration = duration;
    }

    public String name() {
        return name;
    }

    public float duration() {
        return duration;
    }

    /**
     * Resolves metadata for {@code url} and passes it to {@code onResolved}.
     * Invoked synchronously on the caller thread on a cache hit, otherwise on a daemon
     * {@code BerliozMetadata} thread (never on the client thread in that case). Always called exactly once;
     * on failure a fallback with the name derived from the URL and a duration of 0 is delivered.
     */
    public static void resolve(String url, Consumer<MusicMetadata> onResolved) {
        MusicMetadata hit = peek(url);
        if (hit != null) {
            onResolved.accept(hit);
            return;
        }
        Thread t = new Thread(() -> onResolved.accept(resolveBlocking(url)), "BerliozMetadata");
        t.setDaemon(true);
        t.start();
    }

    /** Returns metadata available without blocking (yt-dlp cache, or URL-derived name for direct links), else null. */
    private static MusicMetadata peek(String url) {
        return switch (MusicOrigin.of(url)) {
            case YOUTUBE, SOUNDCLOUD -> YtDlpPlayer.peekMetadata(url);
            case DIRECT -> new MusicMetadata(OpenALStreamPlayer.nameFromUrl(url), 0f);
        };
    }

    /** Fetches metadata, blocking on yt-dlp for YouTube/SoundCloud. Never throws. */
    private static MusicMetadata resolveBlocking(String url) {
        try {
            return switch (MusicOrigin.of(url)) {
                case YOUTUBE, SOUNDCLOUD -> YtDlpPlayer.fetchMetadata(url);
                case DIRECT -> new MusicMetadata(OpenALStreamPlayer.nameFromUrl(url), 0f);
            };
        } catch (Exception e) {
            LOGGER.warn("Metadata resolution failed for {}: {}", url, e.toString());
            return new MusicMetadata(OpenALStreamPlayer.nameFromUrl(url), 0f);
        }
    }
}
