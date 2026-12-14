package vai.berlioz.client.music.loader;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Consumer;
import vai.berlioz.client.config.BerliozConfig;

/**
 * Owns the music channel (one track at a time) and exposes its playback controls.
 */
public class ExternalMusicManager {

    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/Manager");

    private static final ExternalMusicManager INSTANCE = new ExternalMusicManager();

    private final MusicChannel music = new MusicChannel("music");
    // private final MusicChannel sfx = new MusicChannel("sfx");

    /** Invoked when the current track plays to its end. Wired by {@link PlaylistPlayer}. */
    public Runnable onTrackFinished = () -> { };

    /** Invoked when loading or streaming the current track fails. Wired by {@link PlaylistPlayer}. */
    public Runnable onTrackError = () -> { };

    /** Invoked when a track actually starts producing audio. */
    public Runnable onTrackStarted = () -> { };

    /** Invoked when a track loaded with {@link #loadHeldAt} has audio ready and waits for {@link #releaseStart}. */
    public Runnable onReadyToStart = () -> { };

    private ExternalMusicManager() {
        music.onTrackFinished = () -> onTrackFinished.run();
        music.onTrackError = () -> onTrackError.run();
        music.onTrackStarted = () -> onTrackStarted.run();
        music.onReadyToStart = () -> onReadyToStart.run();
    }

    /** Returns the singleton instance. */
    public static ExternalMusicManager getInstance() {
        return INSTANCE;
    }

    /** Returns the music channel (the only channel currently in use). */
    public MusicChannel music() {
        return music;
    }

    // public MusicChannel sfx() {
    //     return sfx;
    // }

    /**
     * Registers the end-of-client-tick hook that ticks the music channel and, when
     * {@code coverMcSounds} is enabled, silences vanilla music while a Berlioz track is active.
     */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            INSTANCE.music.tick();
            // INSTANCE.sfx.tick();
            if (INSTANCE.music.isActive() && BerliozConfig.get().coverMcSounds) client.getMusicManager().stopPlaying();
        });
    }

    /**
     * Warms up a URL ahead of playback: caches the stream for YouTube/SoundCloud (yt-dlp) or resolves
     * metadata for direct links. Does nothing if the origin is disabled in the config.
     */
    public void preload(String url) {
        if (!isOriginAllowed(url)) return;
        switch (MusicOrigin.of(url)) {
            case YOUTUBE, SOUNDCLOUD -> YtDlpPlayer.preload(url,
                    () -> LOGGER.info("Cached stream for: {}", url),
                    err -> LOGGER.warn("Failed to cache {}: {}", url, err));
            case DIRECT -> MusicMetadata.resolve(url, meta ->
                    LOGGER.info("Resolved metadata for: {} ({})", url, meta.name()));
        }
    }

    /** Re-initializes the OpenAL state of the music channel after Minecraft reloads its sound engine. */
    public void handleSoundEngineReload() {
        LOGGER.info("MC sound engine reloaded - reinitializing OpenAL.");
        music.onSoundEngineReload();
        // sfx.onSoundEngineReload();
    }

    /**
     * Starts a track on the music channel.
     *
     * @param offsetSeconds start position in seconds
     * @param fadeSeconds   fade-in duration in seconds
     * @param title         display title, may be empty
     * @param onError       receives an error message if loading fails
     */
    public void loadAt(String url, float offsetSeconds, MusicChannel.Bus bus, float fadeSeconds, String title,
            Consumer<String> onError) {
        music.loadAt(url, offsetSeconds, bus, fadeSeconds, title, false, onError);
    }

    /**
     * Same as {@link #loadAt(String, float, MusicChannel.Bus, float, String, Consumer)}, but the track waits
     * once ready: {@link #onReadyToStart} fires and {@link #releaseStart(float)} starts it at the given position.
     */
    public void loadHeldAt(String url, float offsetSeconds, MusicChannel.Bus bus, float fadeSeconds, String title,
            Consumer<String> onError) {
        music.loadAt(url, offsetSeconds, bus, fadeSeconds, title, true, onError);
    }

    /** Starts a track loaded with {@link #loadHeldAt}, aligned on {@code targetSeconds} (NaN: as is). */
    public void releaseStart(float targetSeconds) {
        music.releaseStart(targetSeconds);
    }

    /** Fades the music out using the channel's default fade, then stops it. */
    public void fadeOutAndStop() {
        music.fadeOutAndStop();
    }

    /** Fades the music out over {@code fadeSeconds} seconds, then stops it. */
    public void fadeOutAndStop(float fadeSeconds) {
        music.fadeOutAndStop(fadeSeconds);
    }

    public void pause() {
        music.pause();
    }

    public void unpause() {
        music.unpause();
    }

    public void stop() {
        music.stop();
    }

    /** Seeks the current track to {@code seconds}. */
    public void setTime(float seconds) {
        music.setTime(seconds);
    }

    /** Returns the playback position in seconds. */
    public float getTime() {
        return music.getTime();
    }

    /** Returns the track duration in seconds. */
    public float getDuration() {
        return music.getDuration();
    }

    public String getTrackName() {
        return music.getTrackName();
    }

    public String getTrackUrl() {
        return music.getTrackUrl();
    }

    /** Sets the user volume slider gain. */
    public void setSliderGain(float gain) {
        music.setSliderGain(gain);
    }

    public float getSliderGain() {
        return music.getSliderGain();
    }

    public void setMuted(boolean muted) {
        music.setMuted(muted);
    }

    public boolean isMuted() {
        return music.isMuted();
    }

    /** Returns the duration in seconds of the last track that finished playing. */
    public float getLastFinishedDuration() {
        return music.getLastFinishedDuration();
    }

    public boolean isActive() {
        return music.isActive();
    }

    /** Returns the bus the current track was started on. */
    public MusicChannel.Bus currentBus() {
        return music.getBus();
    }

    /** Returns whether {@code url} is an http(s) URL whose origin is enabled in {@link BerliozConfig}. */
    static boolean isOriginAllowed(String url) {
        if (!MusicOrigin.isHttp(url)) return false;
        BerliozConfig cfg = BerliozConfig.get();
        return switch (MusicOrigin.of(url)) {
            case YOUTUBE -> cfg.allowYoutube;
            case SOUNDCLOUD -> cfg.allowSoundcloud;
            case DIRECT -> cfg.allowRaw;
        };
    }

    /** Creates the player matching the URL origin: yt-dlp for YouTube/SoundCloud, direct streaming otherwise. */
    static MusicSourcePlayer createPlayer(String url, Consumer<String> onError) {
        MusicOrigin origin = MusicOrigin.of(url);
        LOGGER.debug("{} player selected.", origin);
        return switch (origin) {
            case YOUTUBE, SOUNDCLOUD -> new YtDlpPlayer(url, onError);
            case DIRECT -> new DirectMusicPlayer(url, onError);
        };
    }
}
