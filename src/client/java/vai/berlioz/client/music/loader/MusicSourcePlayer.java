package vai.berlioz.client.music.loader;

/**
 * Playback backend for a single audio track, driven by a {@link MusicChannel}.
 * <p>
 * All methods are expected to be called from the client main thread; completion callbacks may be
 * invoked from {@link #tick()} only.
 */
public interface MusicSourcePlayer {

    /** Starts playback from the beginning (or from the position previously set with {@link #setTime(float)}). */
    void play();

    void pause();

    void unpause();

    /**
     * Seeks to the given position, restarting playback from there.
     *
     * @param seconds target position in seconds
     */
    void setTime(float seconds);

    /** Returns the current playback position in seconds. */
    float getTime();

    /** Returns the track length in seconds, or 0 when unknown. */
    default float getDuration() { return 0f; }

    /** Returns the display name of the track, or an empty string when unknown. */
    default String getName() { return ""; }

    /** Sets the callback run when the track has played to its end. Default implementation ignores it. */
    default void setOnFinished(Runnable onFinished) { }

    /** Sets the callback run once when audio actually starts playing. Default implementation ignores it. */
    default void setOnStarted(Runnable onStarted) { }

    /**
     * Holds the start of the next {@link #play()} run: once audio is decoded and ready, the player waits for
     * {@link #releaseStart(float)} instead of playing. Used to align a listener on the server timeline.
     * Default implementation ignores it (playback starts as usual).
     */
    default void setStartGate(boolean hold) { }

    /** Sets the callback run once when a held start has audio ready. Default implementation ignores it. */
    default void setOnReadyToStart(Runnable onReadyToStart) { }

    /**
     * Releases a held start, first moving to {@code targetSeconds} by skipping decoded audio (behind) or
     * delaying the start (ahead); a large gap falls back to a real seek. NaN releases without correction.
     */
    default void releaseStart(float targetSeconds) { }

    /** Stops playback and releases resources. */
    void stop();

    /**
     * Sets the output gain.
     *
     * @param volume linear gain, 0 (silent) to 1 (full)
     */
    void setVolume(float volume);

    /** Per-client-tick update; pumps audio buffers and fires callbacks. */
    void tick();

    /** Notifies that the Minecraft sound engine was reloaded, so any audio resources must be recreated. */
    void onSoundEngineReload();
}
