package vai.berlioz.client.music.loader;

import org.lwjgl.BufferUtils;
import org.lwjgl.openal.AL10;
import org.lwjgl.openal.ALC10;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.nio.ByteBuffer;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.function.Consumer;

/**
 * Streams 16-bit stereo PCM to a dedicated OpenAL source.
 * <p>
 * A daemon decode thread (running the subclass {@link #decode(float)}) pushes PCM chunks into a queue via
 * {@link #offerPcm(byte[], int)}. The client thread, in {@link #tick()}, uploads those chunks into a ring of
 * OpenAL buffers, starts the source and detects the end of playback. The source is head-relative with no
 * attenuation, so the audio is non-positional.
 * <p>
 * The OpenAL context may be destroyed or replaced (sound engine reload); the player then drops its AL state and
 * lazily recreates it while decoding continues.
 */
public abstract class OpenALStreamPlayer implements MusicSourcePlayer {

    protected static final Logger LOGGER = LoggerFactory.getLogger("Berlioz/Player");

    /** Size in bytes of one PCM chunk (about 23 ms at 44100 Hz stereo 16-bit). */
    static final int CHUNK_SIZE = 4096;
    /** Number of OpenAL buffers cycled through the source queue. */
    private static final int NB_BUFFERS = 8;
    /** Decoded chunks needed before a held start reports ready (about 0.37 s of audio). */
    private static final int READY_CHUNKS = 16;
    /** Longest wait in ms for {@link #releaseStart(float)} before a held start plays uncorrected. */
    private static final long HOLD_TIMEOUT_MS = 7000L;
    /** Start corrections smaller than this, in seconds, are ignored. */
    private static final float MIN_CORRECTION_S = 0.05f;
    /** Start corrections larger than this, in seconds, use a real seek instead of skipping or delaying. */
    private static final float MAX_SOFT_CORRECTION_S = 15f;

    /** Receives a decode error message, called from {@link #tick()} on the client thread. */
    protected final Consumer<String> onError;

    /** PCM chunks produced by the decode thread and not yet uploaded to OpenAL. */
    private final ConcurrentLinkedQueue<byte[]> pcmQueue = new ConcurrentLinkedQueue<>();
    /** Sample rate in Hz of the PCM data; 0 until the decoder has published it. */
    private volatile int sampleRate = 0;
    private final AtomicBoolean decodeFinished = new AtomicBoolean(false);
    /** Message of the failure that ended the decode thread, or null; consumed by {@link #tick()}. */
    private volatile String decodeError = null;

    /** OpenAL source id, valid only while {@link #alReady}. */
    private int alSource = 0;
    private final int[] alBuffers = new int[NB_BUFFERS];
    /** OpenAL buffers not currently queued on the source. */
    private final ArrayDeque<Integer> freeBuffers = new ArrayDeque<>();
    private boolean alReady = false;
    /** Handle of the AL context that owns {@link #alSource}. */
    private long alContextHandle = 0;

    /** Track length in seconds, 0 when unknown. */
    private volatile float duration = 0f;
    private volatile String name = "";
    /** Linear gain in [0, 1]. */
    private volatile float volume = 1.0f;
    /** Sample frames fully played by the current source since the last {@link #play()}. */
    private long processedSamples = 0;
    /** Sample frames currently queued on the source. */
    private long samplesInQueue = 0;
    /** Start position in seconds consumed by the next {@link #play()}. */
    private volatile float seekSeconds = 0f;
    /** Position in seconds where the current playback run started; base of {@link #getTime()}. */
    private volatile float playbackStartSecs = 0f;
    private Thread decodeThread;
    /** True between {@link #play()} and the end, error or {@link #stop()}. */
    private volatile boolean active = false;
    private volatile boolean paused = false;
    private volatile Runnable onFinished = () -> { };
    private volatile Runnable onStarted = () -> { };
    /** True once {@link #onStarted} has been run for the current playback run. */
    private boolean startReported = false;
    /** Set by {@link #setStartGate(boolean)}; consumed by the next {@link #play()}. */
    private volatile boolean startGateRequested = false;
    /** True while a held start waits for {@link #releaseStart(float)}: audio is decoded but not played. */
    private boolean holding = false;
    /** True once {@link #onReadyToStart} has been run for the current held start. */
    private boolean readyReported = false;
    /** Epoch ms at which the held start became ready. */
    private long holdSinceMs = 0L;
    /** Sample frames still to drop from the decoded audio before playing (start correction when behind). */
    private long pendingSkipFrames = 0L;
    /** Epoch ms before which the source must not start (start correction when ahead); 0 for none. */
    private long startNotBeforeMs = 0L;
    private volatile Runnable onReadyToStart = () -> { };

    protected OpenALStreamPlayer(Consumer<String> onError) {
        this.onError = onError;
    }

    /**
     * Starts the decode thread from the pending seek position. Does nothing if a decode thread is still alive.
     * Playback itself begins in {@link #tick()} once the sample rate is known and buffers are queued.
     */
    @Override
    public void play() {
        if (decodeThread != null && decodeThread.isAlive()) return;

        active = true;
        paused = false;
        decodeFinished.set(false);
        decodeError = null;
        pcmQueue.clear();
        sampleRate = 0;

        float startSec = seekSeconds;
        seekSeconds = 0f;
        playbackStartSecs = startSec;
        processedSamples = 0;
        samplesInQueue = 0;
        startReported = false;
        holding = startGateRequested;
        startGateRequested = false;
        readyReported = false;
        pendingSkipFrames = 0L;
        startNotBeforeMs = 0L;

        decodeThread = new Thread(() -> {
            try {
                decode(startSec);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (Exception e) {
                String msg = e.getMessage();
                decodeError = (msg != null) ? msg : e.getClass().getSimpleName();
                LOGGER.error("Decode error: {}", decodeError);
            } finally {
                decodeFinished.set(true);
            }
        }, "BerliozDecode");
        decodeThread.setDaemon(true);
        decodeThread.start();
    }

    /**
     * Client-thread pump. Handles AL context loss, forwards decode errors to {@code onError}, lazily creates
     * the AL source, recycles processed buffers, uploads queued PCM, applies the volume, (re)starts the source
     * and fires {@code onStarted} / {@code onFinished}. Finished means: source stopped, nothing queued, decoder
     * done and PCM queue drained.
     */
    @Override
    public void tick() {
        if (!active) return;

        long currentContext = ALC10.alcGetCurrentContext();

        if (currentContext == 0) {
            if (alReady) {
                LOGGER.debug("AL context gone - dropping source (decode kept alive).");
                abandonALState();
            }
            return;
        }

        if (alReady && currentContext != alContextHandle) {
            LOGGER.info("AL context changed - reinitializing OpenAL source.");
            abandonALState();
        }

        if (decodeError != null) {
            String err = decodeError;
            decodeError = null;
            active = false;
            cleanupAL();
            onError.accept(err);
            return;
        }

        if (!alReady && sampleRate > 0) initAL();
        if (!alReady) return;

        int processed = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_PROCESSED);
        for (int i = 0; i < processed; i++) {
            int buf = AL10.alSourceUnqueueBuffers(alSource);
            int bufBytes = AL10.alGetBufferi(buf, AL10.AL_SIZE);
            long bufSamples = bufBytes / 4L;
            processedSamples += bufSamples;
            samplesInQueue -= bufSamples;
            freeBuffers.offer(buf);
        }

        if (holding && holdStart()) {
            AL10.alSourcef(alSource, AL10.AL_GAIN, volume);
            return;
        }

        while (!freeBuffers.isEmpty()) {
            byte[] pcm = pcmQueue.poll();
            if (pcm == null) break;
            if (pendingSkipFrames > 0) {
                long frames = pcm.length / 4L;
                if (frames <= pendingSkipFrames) {
                    pendingSkipFrames -= frames;
                    continue;
                }
                pcm = Arrays.copyOfRange(pcm, (int) (pendingSkipFrames * 4L), pcm.length);
                pendingSkipFrames = 0L;
            }
            int buf = freeBuffers.remove();
            ByteBuffer bb = BufferUtils.createByteBuffer(pcm.length);
            bb.put(pcm).flip();
            AL10.alBufferData(buf, AL10.AL_FORMAT_STEREO16, bb, sampleRate);
            AL10.alSourceQueueBuffers(alSource, buf);
            samplesInQueue += pcm.length / 4L;
        }

        AL10.alSourcef(alSource, AL10.AL_GAIN, volume);

        int state = AL10.alGetSourcei(alSource, AL10.AL_SOURCE_STATE);
        if (state != AL10.AL_PLAYING) {
            int queued = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_QUEUED);
            if (paused) { } else if (queued > 0 && System.currentTimeMillis() >= startNotBeforeMs) {
                AL10.alSourcePlay(alSource);
                if (!startReported) {
                    startReported = true;
                    onStarted.run();
                }
            } else if (queued == 0 && decodeFinished.get() && pcmQueue.isEmpty()) {
                LOGGER.info("Playback finished.");
                active = false;
                cleanupAL();
                onFinished.run();
            }
        }
    }

    /**
     * Keeps a held start waiting: reports readiness once enough audio is decoded, and gives up after
     * {@link #HOLD_TIMEOUT_MS} without a release.
     *
     * @return true while the start is still held
     */
    private boolean holdStart() {
        if (!readyReported) {
            if (pcmQueue.size() >= READY_CHUNKS || decodeFinished.get()) {
                readyReported = true;
                holdSinceMs = System.currentTimeMillis();
                onReadyToStart.run();
            }
        } else if (System.currentTimeMillis() - holdSinceMs > HOLD_TIMEOUT_MS) {
            LOGGER.warn("No timeline position received, starting uncorrected.");
            holding = false;
        }
        return holding;
    }

    /** Drops the AL state without deleting it (the old context is gone); {@link #tick()} recreates it. */
    @Override
    public void onSoundEngineReload() {
        if (alReady) {
            LOGGER.info("Sound engine reload detected - AL reinitialization pending.");
            abandonALState();
        }
    }

    /** Interrupts the decode thread, releases the AL source and discards pending PCM. Callbacks are not fired. */
    @Override
    public void stop() {
        active = false;
        Thread t = decodeThread;
        decodeThread = null;
        if (t != null) t.interrupt();
        cleanupAL();
        pcmQueue.clear();
    }

    @Override
    public void pause() {
        paused = true;
        if (alReady) AL10.alSourcePause(alSource);
    }

    @Override
    public void unpause() {
        paused = false;
        if (alReady) AL10.alSourcePlay(alSource);
    }

    /** Seeks by stopping and restarting the decoder at the given position; the stream is re-read from the start. */
    @Override
    public void setTime(float seconds) {
        seekSeconds = seconds;
        stop();
        play();
    }

    /** Returns the start position of the run plus the played samples, in seconds. */
    @Override
    public float getTime() {
        if (!alReady || sampleRate == 0) return playbackStartSecs;
        return playbackStartSecs + processedSamples / (float) sampleRate;
    }

    /** Sets the gain, clamped to [0, 1]; applied to the AL source on the next {@link #tick()}. */
    @Override
    public void setVolume(float volume) {
        this.volume = Math.max(0f, Math.min(1f, volume));
    }

    @Override
    public void setStartGate(boolean hold) {
        this.startGateRequested = hold;
    }

    @Override
    public void setOnReadyToStart(Runnable onReadyToStart) {
        this.onReadyToStart = (onReadyToStart != null) ? onReadyToStart : () -> { };
    }

    /**
     * Releases a held start at {@code targetSeconds}: behind the target, the gap is dropped from the decoded
     * audio; ahead of it, the start is delayed by the gap. Gaps over {@link #MAX_SOFT_CORRECTION_S} seek
     * instead (the stream restarts). NaN, or a gap under {@link #MIN_CORRECTION_S}, plays as is.
     */
    @Override
    public void releaseStart(float targetSeconds) {
        if (!holding) return;
        holding = false;
        if (Float.isNaN(targetSeconds) || sampleRate == 0) return;
        float gap = targetSeconds - playbackStartSecs;
        if (Math.abs(gap) < MIN_CORRECTION_S) return;
        LOGGER.info("Aligning start on the timeline: {}s -> {}s", playbackStartSecs, targetSeconds);
        if (Math.abs(gap) > MAX_SOFT_CORRECTION_S) {
            setTime(Math.max(0f, targetSeconds));
        } else if (gap > 0f) {
            pendingSkipFrames = Math.round(gap * sampleRate);
            playbackStartSecs = targetSeconds;
        } else {
            startNotBeforeMs = System.currentTimeMillis() + Math.round(-gap * 1000f);
        }
    }

    @Override
    public void setOnStarted(Runnable onStarted) {
        this.onStarted = (onStarted != null) ? onStarted : () -> { };
    }

    @Override
    public void setOnFinished(Runnable onFinished) {
        this.onFinished = (onFinished != null) ? onFinished : () -> { };
    }

    /**
     * Creates the AL source and buffers in the current context. The source is relative to the listener at the
     * origin with no rolloff, then HRTF is requested on the device.
     */
    private void initAL() {
        alContextHandle = ALC10.alcGetCurrentContext();
        alSource = AL10.alGenSources();
        AL10.alGenBuffers(alBuffers);
        for (int b : alBuffers) freeBuffers.offer(b);

        AL10.alSourcei(alSource, AL10.AL_SOURCE_RELATIVE, AL10.AL_TRUE);
        AL10.alSource3f(alSource, AL10.AL_POSITION, 0f, 0f, 0f);
        AL10.alSourcef(alSource, AL10.AL_ROLLOFF_FACTOR, 0.0f);

        enableHrtf();
        alReady = true;
        LOGGER.info("OpenAL source initialized (id={}, sampleRate={}Hz).", alSource, sampleRate);
    }

    /**
     * Asks OpenAL Soft to enable HRTF on the current device, through reflection on LWJGL's {@code SOFTHrtf}.
     * Silently does nothing when the extension or class is missing.
     */
    private static void enableHrtf() {
        try {
            final int ALC_HRTF_SOFT = 0x1992;
            long ctx    = ALC10.alcGetCurrentContext();
            long device = ALC10.alcGetContextsDevice(ctx);
            if (!ALC10.alcIsExtensionPresent(device, "ALC_SOFT_HRTF")) return;
            Class<?> cls  = Class.forName("org.lwjgl.openal.SOFTHrtf");
            java.lang.reflect.Method reset = cls.getMethod("alcResetDeviceSOFT", long.class, int[].class);
            reset.invoke(null, device, new int[]{ ALC_HRTF_SOFT, 1, 0 });
            LOGGER.info("OpenAL Soft HRTF enabled.");
        } catch (Exception e) {
            LOGGER.debug("Could not enable HRTF: {}", e.getMessage());
        }
    }

    /** Deletes the source and buffers, but only if the context that created them is still current. */
    private void cleanupAL() {
        if (!alReady) return;
        alReady = false;
        long ctx = ALC10.alcGetCurrentContext();
        if (ctx != 0 && ctx == alContextHandle) {
            AL10.alSourceStop(alSource);
            int queued = AL10.alGetSourcei(alSource, AL10.AL_BUFFERS_QUEUED);
            for (int i = 0; i < queued; i++) AL10.alSourceUnqueueBuffers(alSource);
            AL10.alDeleteSources(alSource);
            AL10.alDeleteBuffers(alBuffers);
            LOGGER.debug("OpenAL source {} released.", alSource);
        }
        freeBuffers.clear();
        alSource = 0;
        alContextHandle = 0;
    }

    /** Forgets the AL source and buffers without calling OpenAL (the context is gone or replaced). */
    private void abandonALState() {
        alReady         = false;
        alSource        = 0;
        alContextHandle = 0;
        freeBuffers.clear();
        samplesInQueue  = 0;
    }

    @Override
    public float getDuration() { return this.duration; }

    @Override
    public String getName() { return this.name; }

    /** Publishes the PCM sample rate in Hz; must be called by the decoder before the first chunk is offered. */
    protected final void setSampleRate(int rate) {
        this.sampleRate = rate;
    }

    /** Publishes the track length in seconds. */
    protected final void setDuration(float seconds) { this.duration = seconds; }

    /** Sets the display name; null becomes an empty string. */
    protected final void setName(String n) {
        this.name = (n == null) ? "" : n;
    }

    /**
     * Derives a display name from a URL: the video id for YouTube URLs, otherwise the last path segment without
     * extension, with '-' and '_' replaced by spaces. Returns the URL itself if it cannot be parsed.
     */
    protected static String nameFromUrl(String url) {
        try {
            java.net.URI uri = new java.net.URI(url);
            String host = uri.getHost();
            if (host != null && (host.contains("youtube.com") || host.contains("youtu.be"))) {
                String query = uri.getQuery();
                if (query != null) {
                    for (String param : query.split("&")) {
                        if (param.startsWith("v=")) return param.substring(2);
                    }
                }
                // youtu.be/<id>
                String path = uri.getPath();
                String id = path.substring(path.lastIndexOf('/') + 1);
                return id.isEmpty() ? url : id;
            }
            String path = uri.getPath();
            String last = path.substring(path.lastIndexOf('/') + 1);
            int dot = last.lastIndexOf('.');
            String raw = (dot > 0) ? last.substring(0, dot) : last;
            return raw.replace('-', ' ').replace('_', ' ');
        } catch (Exception e) {
            return url;
        }
    }

    /**
     * Queues a copy of the first {@code len} bytes of {@code data} (16-bit stereo PCM) for playback. Called from the
     * decode thread; blocks while more than 128 chunks (about 3 seconds) are pending, to throttle the decoder.
     *
     * @throws InterruptedException if the decode thread was interrupted
     */
    protected final void offerPcm(byte[] data, int len) throws InterruptedException {
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
        byte[] chunk = (len == data.length) ? data.clone() : java.util.Arrays.copyOf(data, len);
        pcmQueue.offer(chunk);
        while (pcmQueue.size() > 128 && !Thread.currentThread().isInterrupted())
            Thread.sleep(10);
    }

    /**
     * Decodes the source on the decode thread: calls {@link #setSampleRate(int)} (and optionally
     * {@link #setDuration(float)}), then feeds PCM through {@link #offerPcm(byte[], int)} until the end or interruption.
     *
     * @param seekSeconds position in seconds at which to start decoding
     * @throws Exception any failure; its message is reported through {@code onError}
     */
    protected abstract void decode(float seekSeconds) throws Exception;
}
