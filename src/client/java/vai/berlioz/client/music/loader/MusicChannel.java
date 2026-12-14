package vai.berlioz.client.music.loader;

import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import vai.berlioz.client.config.BerliozConfig;

/**
 * One logical audio channel: owns the current {@link MusicSourcePlayer}, its volume (bus, slider, mute, fade) and
 * an optional outgoing player used for cross-fades. Currently the only channel kind.
 * <p>
 * Must be ticked once per client tick via {@link #tick()}. Player callbacks may arrive from other threads; they are
 * flagged and dispatched to {@link #onTrackFinished}, {@link #onTrackError} and {@link #onTrackStarted} on the next tick.
 */
public final class MusicChannel {

    /** Volume category of a track; each bus has its own volume in {@link BerliozConfig}. */
    public enum Bus { SERVER, DJ, AMBIENT }
    //public enum Bus { SERVER, DJ, AMBIENT, SFX }

    private static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/Channel");

    /** Fade-duration sentinel meaning "use the fade configured by the client". */
    public static final float FADE_CLIENT_DEFAULT = -1f;

    private static final float TICKS_PER_SECOND = 20f;

    private final String name;

    private MusicSourcePlayer currentPlayer = null;
    private String currentUrl = "";
    /** Title supplied with the load request; takes precedence over the player's own name when not empty. */
    private String titleOverride = "";

    private Bus bus = Bus.DJ;
    /** User-controlled gain multiplier (linear, 0 or more). */
    private float sliderGain = 1f;
    private boolean muted = false;
    /** Current fade level of the current player, linear 0..1 (mapped to dB by {@link #curvedFade(float)}). */
    private float fadeGain = 1f;
    private float fadeTarget = 1f;
    /** Change of {@link #fadeGain} per tick. */
    private float fadeStep = 0f;
    /** When set, the channel stops once the fade reaches its target. */
    private boolean stopAfterFade = false;

    /** Previous player still fading out during a cross-fade; null when none. */
    private MusicSourcePlayer outgoingPlayer = null;
    private Bus outgoingBus = Bus.DJ;
    private float outgoingGain = 0f;
    /** Decrease of {@link #outgoingGain} per tick. */
    private float outgoingStep = 0f;
    /** Ticks left during which the new player stays silent while the outgoing one fades out. */
    private int holdTicks = 0;
    /** Fade-in duration in seconds to run when the hold ends; 0 means jump straight to full gain. */
    private float fadeInAfterHold = 0f;
    /** Incremented on each load so that callbacks of replaced players are ignored. */
    private volatile int generation = 0;

    private volatile boolean trackFinishedPending = false;
    /** Duration in seconds of the last track that finished normally, 0 after an error. */
    private float lastFinishedDuration = 0f;
    private volatile boolean trackErroredPending = false;
    private volatile boolean trackStartedPending = false;
    private volatile boolean readyToStartPending = false;

    /** Run on the client thread when the current track has played to its end. */
    public Runnable onTrackFinished = () -> { };

    /** Run on the client thread when the current track failed to load or decode. */
    public Runnable onTrackError = () -> { };

    /** Run on the client thread when audio of the current track actually starts. */
    public Runnable onTrackStarted = () -> { };

    /** Run on the client thread when a track loaded with a held start has audio ready (see {@link #releaseStart}). */
    public Runnable onReadyToStart = () -> { };

    MusicChannel(String name) {
        this.name = name;
    }

    /** Ticks the players, advances fades and hold, then dispatches pending finished/error/started events. */
    void tick() {
        MusicSourcePlayer p = currentPlayer;
        if (p != null) {
            p.tick();
            advanceFade();
        }
        advanceOutgoing();
        if (holdTicks > 0 && --holdTicks == 0) endHold();
        if (trackFinishedPending) {
            trackFinishedPending = false;
            handleTrackFinished();
        }
        if (trackErroredPending) {
            trackErroredPending = false;
            handleTrackError();
        }
        if (trackStartedPending) {
            trackStartedPending = false;
            onTrackStarted.run();
        }
        if (readyToStartPending) {
            readyToStartPending = false;
            onReadyToStart.run();
        }
    }

    /** Releases the held start of the current track at a timeline position, NaN for none (see {@link MusicSourcePlayer#releaseStart}). */
    public void releaseStart(float targetSeconds) {
        if (currentPlayer != null) currentPlayer.releaseStart(targetSeconds);
    }

    /** Same as {@link #loadAt(String, float, Bus, float, String, Consumer)} with no title override. */
    public void loadAt(String url, float offsetSeconds, Bus bus, float fadeSeconds, Consumer<String> onError) {
        loadAt(url, offsetSeconds, bus, fadeSeconds, "", onError);
    }

    /**
     * Replaces the current track with the given URL, starting at an offset.
     * <p>
     * If something is audible and the fade is positive, the old player is cross-faded out: the new one stays
     * silent for the fade-out time, then fades in. For the same URL or an {@link Bus#AMBIENT} track the fade is
     * split in half between fade-out and fade-in; otherwise the full duration is used for the fade-out and the new
     * track starts at full gain after the hold. With no fade the old player is stopped immediately.
     * If the origin is disabled in the config, {@code onError} is called and nothing changes.
     *
     * @param offsetSeconds start position in seconds
     * @param fadeSeconds   fade duration in seconds, or {@link #FADE_CLIENT_DEFAULT} for the configured one
     * @param title         display title overriding the player's name, null or blank for none
     * @param onError       called with a message on load failure; for player errors the channel also fires
     *                      {@link #onTrackError} on the next tick (not for the disabled-origin rejection)
     */
    public void loadAt(String url, float offsetSeconds, Bus bus, float fadeSeconds, String title,
                       Consumer<String> onError) {
        loadAt(url, offsetSeconds, bus, fadeSeconds, title, false, onError);
    }

    /**
     * Same as {@link #loadAt(String, float, Bus, float, String, Consumer)}; with {@code holdStart}, the track
     * does not start by itself once ready: {@link #onReadyToStart} fires and {@link #releaseStart} starts it.
     */
    public void loadAt(String url, float offsetSeconds, Bus bus, float fadeSeconds, String title, boolean holdStart,
                       Consumer<String> onError) {
        if (!ExternalMusicManager.isOriginAllowed(url)) {
            onError.accept("This source is disabled in the Berlioz config");
            return;
        }
        float total = MusicChannel.resolveFade(fadeSeconds);
        boolean audible = currentPlayer != null && !trackFinishedPending && holdTicks == 0;
        float fadeOut = 0f;
        float fadeIn = 0f;
        if (audible && total > 0f) {
            if (url.equals(currentUrl) || bus == Bus.AMBIENT) {
                fadeOut = total / 2f;
                fadeIn = total / 2f;
            } else {
                fadeOut = total;
            }
        }

        stopOutgoing();
        if (currentPlayer != null) {
            if (fadeOut > 0f) {
                outgoingPlayer = currentPlayer;
                outgoingBus = this.bus;
                outgoingGain = fadeGain;
                outgoingStep = outgoingGain / MusicChannel.ticks(fadeOut);
            } else {
                currentPlayer.stop();
            }
        }
        resetFadeFull();

        this.bus = bus;
        this.currentUrl = url;
        this.titleOverride = title == null ? "" : title.strip();
        LOGGER.info("[{}] Loading ordered URL at {}s (fade out {}s, in {}s): {}",
                name, offsetSeconds, fadeOut, fadeIn, url);
        int gen = ++generation;
        trackFinishedPending = false;
        trackErroredPending = false;
        Consumer<String> reportAndAdvance = err -> {
            onError.accept(err);
            if (gen == this.generation) this.trackErroredPending = true;
        };
        currentPlayer = ExternalMusicManager.createPlayer(url, reportAndAdvance);
        currentPlayer.setOnFinished(() -> {
            if (gen == this.generation) this.trackFinishedPending = true;
        });
        trackStartedPending = false;
        currentPlayer.setOnStarted(() -> {
            if (gen == this.generation) this.trackStartedPending = true;
        });
        readyToStartPending = false;
        currentPlayer.setStartGate(holdStart);
        currentPlayer.setOnReadyToStart(() -> {
            if (gen == this.generation) this.readyToStartPending = true;
        });
        if (outgoingPlayer != null) {
            holdTicks = MusicChannel.ticks(fadeOut);
            fadeInAfterHold = fadeIn;
            fadeGain = 0f;
            fadeTarget = 0f;
        }
        applyGain();
        currentPlayer.setTime(offsetSeconds);
    }

    /** Fades out with the client-configured duration, then stops. */
    public void fadeOutAndStop() {
        fadeOutAndStop(FADE_CLIENT_DEFAULT);
    }

    /**
     * Fades the current player to silence, then stops it. Stops immediately if the new player is still held silent.
     *
     * @param fadeSeconds fade duration in seconds, or {@link #FADE_CLIENT_DEFAULT}
     */
    public void fadeOutAndStop(float fadeSeconds) {
        if (currentPlayer == null) return;
        if (holdTicks > 0) {
            // Still silent behind an outgoing fade: nothing to fade, the outgoing one finishes on its own
            currentPlayer.stop();
            currentPlayer = null;
            resetFadeFull();
            return;
        }
        fadeTo(0f, MusicChannel.resolveFade(fadeSeconds), true);
    }

    /** Pauses the current player; any cross-fade is cut short (outgoing player stopped, new one set to full gain). */
    public void pause() {
        stopOutgoing();
        if (holdTicks > 0) {
            holdTicks = 0;
            fadeGain = 1f;
            fadeTarget = 1f;
            applyGain();
        }
        if (currentPlayer != null) currentPlayer.pause();
    }

    public void unpause() {
        if (currentPlayer != null) currentPlayer.unpause();
    }

    /** Stops the current and outgoing players immediately and resets the fade. */
    public void stop() {
        stopOutgoing();
        if (currentPlayer != null) {
            LOGGER.info("[{}] Stopping playback.", name);
            currentPlayer.stop();
            currentPlayer = null;
        }
        resetFadeFull();
    }

    /** Seeks the current player to the given position in seconds; no-op when idle. */
    public void setTime(float seconds) {
        if (currentPlayer != null) currentPlayer.setTime(seconds);
    }

    public float getTime() {
        return (currentPlayer != null) ? currentPlayer.getTime() : 0f;
    }

    public float getDuration() {
        return (currentPlayer != null) ? currentPlayer.getDuration() : 0f;
    }

    /** Returns the title override if set, else the player's name; empty when idle. */
    public String getTrackName() {
        if (currentPlayer == null) return "";
        return titleOverride.isEmpty() ? currentPlayer.getName() : titleOverride;
    }

    public String getTrackUrl() {
        return (currentPlayer != null) ? currentUrl : "";
    }

    /** Returns the duration in seconds of the last track that finished normally; 0 if it ended with an error. */
    public float getLastFinishedDuration() {
        return lastFinishedDuration;
    }

    /** Returns true while a player is attached, including a paused one or one that has not started yet. */
    public boolean isActive() {
        return currentPlayer != null;
    }

    public Bus getBus() {
        return bus;
    }

    public void setSliderGain(float gain) {
        this.sliderGain = Math.max(0f, gain);
        applyGain();
    }

    public float getSliderGain() {
        return sliderGain;
    }

    public void setMuted(boolean muted) {
        this.muted = muted;
        applyGain();
    }

    public boolean isMuted() {
        return muted;
    }

    /** Forwards the sound engine reload to the current and outgoing players. */
    void onSoundEngineReload() {
        MusicSourcePlayer p = currentPlayer;
        if (p != null) p.onSoundEngineReload();
        MusicSourcePlayer out = outgoingPlayer;
        if (out != null) out.onSoundEngineReload();
    }

    /** Attenuation in dB reached when a fade gain is just above 0. */
    private static final double FADE_FLOOR_DB = -80.0;

    /** Pushes the computed volume to the current and outgoing players. */
    private void applyGain() {
        if (currentPlayer != null) currentPlayer.setVolume(volumeFor(bus, fadeGain));
        if (outgoingPlayer != null) outgoingPlayer.setVolume(volumeFor(outgoingBus, outgoingGain));
    }

    /** Returns bus volume x slider x mute x curved fade x global config volume, all linear. */
    private float volumeFor(Bus target, float gain) {
        float mute = muted ? 0f : 1f;
        return MusicChannel.busVolume(target) * sliderGain * mute * MusicChannel.curvedFade(gain)
                * BerliozConfig.get().volGlobal;
    }

    /** Maps a linear fade position (0..1) to a linear gain on a dB ramp from {@link #FADE_FLOOR_DB} to 0 dB. */
    private static float curvedFade(float gain) {
        if (gain <= 0f) return 0f;
        if (gain >= 1f) return 1f;
        return (float) Math.pow(10.0, FADE_FLOOR_DB * (1f - gain) / 20.0);
    }

    /** Returns the given fade in seconds, or the configured fade when it is {@link #FADE_CLIENT_DEFAULT} (negative). */
    private static float resolveFade(float fadeSeconds) {
        return fadeSeconds >= 0f ? fadeSeconds : Math.max(0f, BerliozConfig.get().fade);
    }

    /** Converts seconds to client ticks, at least 1. */
    private static int ticks(float seconds) {
        return Math.max(1, Math.round(seconds * TICKS_PER_SECOND));
    }

    private static float busVolume(Bus target) {
        BerliozConfig cfg = BerliozConfig.get();
        return switch (target) {
            case SERVER -> cfg.volServer;
            case DJ -> cfg.volDj;
            case AMBIENT -> cfg.volAmbient;
            // case SFX -> cfg.volSound;
        };
    }

    /** Resets to full gain with no fade, hold or pending stop. */
    private void resetFadeFull() {
        fadeGain = 1f;
        fadeTarget = 1f;
        fadeStep = 0f;
        stopAfterFade = false;
        holdTicks = 0;
        fadeInAfterHold = 0f;
    }

    /** Ends the silent hold of a cross-fade: fades the new player in, or sets full gain if no fade-in was requested. */
    private void endHold() {
        if (currentPlayer == null) return;
        if (fadeInAfterHold > 0f) {
            fadeTo(1f, fadeInAfterHold, false);
        } else {
            fadeGain = 1f;
            fadeTarget = 1f;
            applyGain();
        }
        fadeInAfterHold = 0f;
    }

    /** Ticks the outgoing player, lowers its gain by one step and stops it once silent. */
    private void advanceOutgoing() {
        MusicSourcePlayer out = outgoingPlayer;
        if (out == null) return;
        out.tick();
        outgoingGain -= outgoingStep;
        if (outgoingGain <= 0f) {
            stopOutgoing();
        } else {
            out.setVolume(volumeFor(outgoingBus, outgoingGain));
        }
    }

    private void stopOutgoing() {
        if (outgoingPlayer != null) {
            outgoingPlayer.stop();
            outgoingPlayer = null;
        }
        outgoingGain = 0f;
        outgoingStep = 0f;
    }

    /**
     * Starts a linear fade of the current player's gain.
     *
     * @param stopAtEnd stop the channel once the target is reached
     */
    private void fadeTo(float target, float seconds, boolean stopAtEnd) {
        this.fadeTarget = target;
        this.stopAfterFade = stopAtEnd;
        this.fadeStep = (target - fadeGain) / Math.max(1f, seconds * TICKS_PER_SECOND);
        if (this.fadeStep == 0f) {
            fadeGain = target;
            applyGain();
        }
    }

    /** Applies one tick of the current fade and performs the pending stop when the target is reached. */
    private void advanceFade() {
        if (fadeGain != fadeTarget) {
            fadeGain += fadeStep;
            if ((fadeStep >= 0f && fadeGain > fadeTarget) || (fadeStep < 0f && fadeGain < fadeTarget)) {
                fadeGain = fadeTarget;
            }
            applyGain();
        }
        if (fadeGain == fadeTarget && stopAfterFade) {
            stopAfterFade = false;
            stop();
        }
    }

    /** Records the finished track's duration, detaches the player and runs {@link #onTrackFinished}. */
    private void handleTrackFinished() {
        lastFinishedDuration = currentPlayer != null ? currentPlayer.getDuration() : 0f;
        currentPlayer = null;
        onTrackFinished.run();
    }

    /** Detaches the failed player, resets the fade and runs {@link #onTrackError}. */
    private void handleTrackError() {
        lastFinishedDuration = 0f;  // an error says nothing about the track's length
        currentPlayer = null;
        resetFadeFull();
        onTrackError.run();
    }
}
