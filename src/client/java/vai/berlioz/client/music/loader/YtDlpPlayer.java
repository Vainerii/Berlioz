package vai.berlioz.client.music.loader;

import java.io.*;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;

/**
 * Streaming player for any site yt-dlp supports (YouTube, SoundCloud, more maybe later): yt-dlp resolves the
 * stream URL, then ffmpeg converts it to PCM. Handles CDN throttling via
 * ffmpeg reconnect. DRM-protected tracks cannot be resolved (yt-dlp fails).
 * <p>
 * Resolved stream info is kept in a static cache shared by all instances (see {@link #preload},
 * {@link #fetchMetadata}). If a stream dies midway, {@link #decode} retries once from the point reached
 * with a freshly resolved URL.
 */
public class YtDlpPlayer extends OpenALStreamPlayer {

    /** PCM sample rate requested from ffmpeg, in Hz. */
    private static final int SAMPLE_RATE = 44100;

    /** Lifetime of a cached stream URL, in milliseconds (4 h): resolved URLs are signed and can expire. */
    private static final long URL_TTL_MS = 4 * 3600_000L;
    /** Resolved info per source URL (the page URL given to yt-dlp). */
    private static final ConcurrentHashMap<String, CachedEntry> CACHE = new ConcurrentHashMap<>();

    /** Resolved stream info stored in {@link #CACHE}. */
    private static final class CachedEntry {
        /** Direct (signed, expiring) media URL. */
        private final String streamUrl;
        private final String title;
        /** Track length in seconds, 0 if unknown. */
        private final float duration;
        /** Epoch millisecond after which the entry is stale. */
        private final long expiryMs;
        /** Epoch millisecond before which the site refuses the stream URL (YouTube pre-roll ad time), 0 if none. */
        private final long availableAtMs;

        CachedEntry(String streamUrl, String title, float duration, long expiryMs, long availableAtMs) {
            this.streamUrl = streamUrl;
            this.title = title;
            this.duration = duration;
            this.expiryMs = expiryMs;
            this.availableAtMs = availableAtMs;
        }

        String streamUrl() {
            return streamUrl;
        }

        String title() {
            return title;
        }

        float duration() {
            return duration;
        }

        long expiryMs() {
            return expiryMs;
        }

        long availableAtMs() {
            return availableAtMs;
        }
    }

    /** Stream info returned by {@link #resolveInfo()}: same data as {@link CachedEntry} without the expiry. */
    private static final class ResolvedInfo {
        private final String streamUrl;
        private final String title;
        /** Track length in seconds, 0 if unknown. */
        private final float duration;
        /** Epoch millisecond before which the stream URL must not be opened, 0 if none. */
        private final long availableAtMs;

        ResolvedInfo(String streamUrl, String title, float duration, long availableAtMs) {
            this.streamUrl = streamUrl;
            this.title = title;
            this.duration = duration;
            this.availableAtMs = availableAtMs;
        }

        String streamUrl() {
            return streamUrl;
        }

        String title() {
            return title;
        }

        float duration() {
            return duration;
        }

        long availableAtMs() {
            return availableAtMs;
        }
    }

    /** Source page URL handed to yt-dlp (also the cache key). */
    private final String url;

    /** Running yt-dlp resolve process, tracked only so {@link #stop()} can kill it. Null when none. */
    private volatile Process ytdlpProcess;
    /** Running ffmpeg decode process, tracked only so {@link #stop()} can kill it. Null when none. */
    private volatile Process ffmpegProcess;

    /**
     * @param url     page URL of the track, resolved lazily by yt-dlp
     * @param onError receives a message when playback fails
     */
    public YtDlpPlayer(String url, Consumer<String> onError) {
        super(onError);
        this.url = url;
    }

    /**
     * Resolves the stream (title, duration, URL), then pipes it through ffmpeg into the PCM queue starting at
     * seekSeconds. Runs on the decoder thread and blocks until the stream ends. If the stream fails or is cut
     * short, drops the cached URL and retries once from the position reached with a fresh URL.
     *
     * @throws InterruptedException if the thread is interrupted (stop or seek)
     * @throws Exception if the binaries are unavailable, resolution fails, or the stream fails twice
     */
    @Override
    protected void decode(float seekSeconds) throws Exception {
        BinaryManager.ensureReady();
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

        ResolvedInfo info = resolveInfo();  // title + duration + stream URL (-> cache)
        setName(info.title());
        if (info.duration() > 0) setDuration(info.duration());
        if (Thread.currentThread().isInterrupted()) throw new InterruptedException();

        setSampleRate(SAMPLE_RATE);

        YtDlpPlayer.waitUntilAvailable(info.availableAtMs());
        StreamResult first = streamOnce(info.streamUrl(), seekSeconds, info.duration());
        if (first.failed) {
            CACHE.remove(url);
            float resumeAt = seekSeconds + first.seconds;
            LOGGER.warn("Stream failed after {}s ({}), retrying from {}s with a fresh URL: {}",
                    first.seconds, first.reason, resumeAt, url);
            ResolvedInfo fresh = resolveInfo();
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            YtDlpPlayer.waitUntilAvailable(fresh.availableAtMs());
            StreamResult second = streamOnce(fresh.streamUrl(), resumeAt, fresh.duration());
            if (second.failed) {
                CACHE.remove(url);
                throw new Exception("stream failed twice (" + second.reason + ")");
            }
        }
        LOGGER.info("Streaming finished.");
    }

    /** Outcome of one {@link #streamOnce} attempt. */
    private static final class StreamResult {
        /** True if ffmpeg exited abnormally or the stream ended before the expected duration. */
        private final boolean failed;
        /** Seconds of audio delivered during this attempt (not including the seek offset). */
        private final float seconds;
        /** Human-readable failure cause; empty on success. */
        private final String reason;

        StreamResult(boolean failed, float seconds, String reason) {
            this.failed = failed;
            this.seconds = seconds;
            this.reason = reason;
        }
    }

    /** A stream that ends this many seconds before the known duration counts as cut. */
    private static final float TRUNCATION_TOLERANCE_S = 5f;
    /** PCM byte rate: 44.1 kHz, 2 channels, 16-bit samples. */
    private static final int BYTES_PER_SECOND = SAMPLE_RATE * 2 * 2;
    /** Max characters of ffmpeg stderr kept for error messages (the tail is kept). */
    private static final int STDERR_MAX_CHARS = 500;

    /**
     * Runs one ffmpeg decode of streamUrl (16-bit little-endian stereo PCM at {@link #SAMPLE_RATE}) and feeds
     * the output to {@link #offerPcm}, blocking until EOF or interruption. ffmpeg is killed on exit.
     *
     * @param seekSeconds start offset in seconds
     * @param duration    known track length in seconds, 0 if unknown (disables the truncation check)
     * @return a failed result if ffmpeg exited non-zero or the audio stops well before the duration
     * @throws InterruptedException if the thread is interrupted
     */
    private StreamResult streamOnce(String streamUrl, float seekSeconds, float duration) throws Exception {
        List<String> cmdFfmpeg = new ArrayList<>();
        cmdFfmpeg.add(BinaryManager.getFfmpeg().toString());
        cmdFfmpeg.add("-hide_banner");
        cmdFfmpeg.add("-loglevel");
        cmdFfmpeg.add("error");
        // Reconnect on problem (so the next track is not read in the middle of prev one).
        cmdFfmpeg.add("-reconnect");
        cmdFfmpeg.add("1");
        cmdFfmpeg.add("-reconnect_streamed");
        cmdFfmpeg.add("1");
        cmdFfmpeg.add("-reconnect_delay_max");
        cmdFfmpeg.add("5");
        if (seekSeconds > 0) {
            cmdFfmpeg.add("-ss");
            cmdFfmpeg.add(String.format(Locale.ROOT, "%.3f", seekSeconds));
        }
        cmdFfmpeg.add("-i");
        cmdFfmpeg.add(streamUrl);
        cmdFfmpeg.add("-f");
        cmdFfmpeg.add("s16le");
        cmdFfmpeg.add("-ar");
        cmdFfmpeg.add(String.valueOf(SAMPLE_RATE));
        cmdFfmpeg.add("-ac");
        cmdFfmpeg.add("2");
        cmdFfmpeg.add("pipe:1");

        Process ffmpeg = new ProcessBuilder(cmdFfmpeg).start();
        ffmpegProcess = ffmpeg;
        StringBuilder stderr = new StringBuilder();
        Thread errReader = YtDlpPlayer.drainStderr(ffmpeg, stderr);
        long bytes = 0;
        try {
            LOGGER.info("Streaming started ({}Hz stereo).", SAMPLE_RATE);
            InputStream pcmIn = ffmpeg.getInputStream();
            byte[] buffer = new byte[CHUNK_SIZE];
            int bytesRead;
            while (!Thread.currentThread().isInterrupted() && (bytesRead = pcmIn.read(buffer)) != -1) {
                offerPcm(buffer, bytesRead);
                bytes += bytesRead;
            }
            if (Thread.currentThread().isInterrupted()) throw new InterruptedException();
            ffmpeg.waitFor(5, java.util.concurrent.TimeUnit.SECONDS);
            errReader.join(1000);
        } finally {
            destroySilently(ffmpeg);
            ffmpegProcess = null;
        }

        float seconds = (float) bytes / BYTES_PER_SECOND;
        int exit = ffmpeg.isAlive() ? -1 : ffmpeg.exitValue();
        String err;
        synchronized (stderr) {
            err = stderr.toString().strip();
        }
        if (exit != 0) {
            return new StreamResult(true, seconds, "ffmpeg exit " + exit + (err.isEmpty() ? "" : ": " + err));
        }
        if (duration > 0 && seekSeconds < duration - TRUNCATION_TOLERANCE_S
                && seekSeconds + seconds < duration - TRUNCATION_TOLERANCE_S) {
            return new StreamResult(true, seconds, "stream cut at " + (seekSeconds + seconds) + "s of " + duration + "s");
        }
        return new StreamResult(false, seconds, "");
    }

    /**
     * Starts a daemon thread that reads the process's stderr into sink, keeping only the last
     * {@link #STDERR_MAX_CHARS} characters (lines joined by spaces). Synchronize on sink to read it.
     */
    private static Thread drainStderr(Process process, StringBuilder sink) {
        Thread t = new Thread(() -> {
            try (BufferedReader reader = new BufferedReader(new InputStreamReader(process.getErrorStream()))) {
                for (String line; (line = reader.readLine()) != null; ) {
                    synchronized (sink) {
                        sink.append(line).append(' ');
                        if (sink.length() > STDERR_MAX_CHARS) sink.delete(0, sink.length() - STDERR_MAX_CHARS);
                    }
                }
            } catch (IOException ignored) {}
        }, "BerliozFfmpegStderr");
        t.setDaemon(true);
        t.start();
        return t;
    }

    /** Stops playback and forcibly kills any running yt-dlp / ffmpeg process. */
    @Override
    public void stop() {
        Process yt = ytdlpProcess;
        Process ff = ffmpegProcess;
        ytdlpProcess = null;
        ffmpegProcess = null;
        super.stop();
        destroySilently(yt);
        destroySilently(ff);
    }

    /**
     * Resolves url in the background and caches the result so playback starts faster.
     * If a fresh cache entry exists, onDone runs immediately on the calling thread; otherwise a daemon
     * thread ("BerliozPreload") resolves it and calls onDone or onError (with the exception message).
     */
    public static void preload(String url, Runnable onDone, java.util.function.Consumer<String> onError) {
        CachedEntry cached = CACHE.get(url);
        if (cached != null && System.currentTimeMillis() < cached.expiryMs()) {
            onDone.run();
            return;
        }
        Thread t = new Thread(() -> {
            try {
                BinaryManager.ensureReady();
                fetchAndCache(url, null);
                onDone.run();
            } catch (Exception e) {
                onError.accept(e.getMessage() != null ? e.getMessage() : e.getClass().getSimpleName());
            }
        }, "BerliozPreload");
        t.setDaemon(true);
        t.start();
    }

    public static void clearCache() {
        CACHE.clear();
    }

    /**
     * Returns title and duration of url, resolving it with yt-dlp (blocking) if not cached.
     * A cached entry is used even if its TTL has expired.
     */
    public static MusicMetadata fetchMetadata(String url) throws Exception {
        CachedEntry cached = CACHE.get(url);
        if (cached == null) {
            BinaryManager.ensureReady();
            cached = fetchAndCache(url, null);
        }
        return new MusicMetadata(cached.title(), cached.duration());
    }

    /** Returns cached metadata for url without any network access, or null if not cached. */
    public static MusicMetadata peekMetadata(String url) {
        CachedEntry e = CACHE.get(url);
        return e == null ? null : new MusicMetadata(e.title(), e.duration());
    }

    /** Returns this player's stream info from the cache if fresh, otherwise resolves it via yt-dlp (blocking). */
    private ResolvedInfo resolveInfo() throws Exception {
        CachedEntry cached = CACHE.get(url);
        if (cached != null && System.currentTimeMillis() < cached.expiryMs()) {
            LOGGER.info("Using cached stream info for: {}", url);
            return new ResolvedInfo(cached.streamUrl(), cached.title(), cached.duration(), cached.availableAtMs());
        }
        LOGGER.info("Resolving stream for: {}", url);
        CachedEntry entry = fetchAndCache(url, p -> ytdlpProcess = p);
        return new ResolvedInfo(entry.streamUrl(), entry.title(), entry.duration(), entry.availableAtMs());
    }

    /**
     * Runs yt-dlp (best audio, no playlist) to get title, duration and direct stream URL, and stores the result
     * in {@link #CACHE}. Blocking. The title falls back to a name derived from the URL, the duration to 0.
     *
     * @param processTracker if non-null, receives the yt-dlp process when started and null when finished,
     *                       so the caller can kill it
     * @throws Exception if yt-dlp returns no stream URL
     */
    private static CachedEntry fetchAndCache(String url, java.util.function.Consumer<Process> processTracker) throws Exception {
        List<String> cmd = new ArrayList<>();
        cmd.add(BinaryManager.getYtdlp().toString());
        cmd.addAll(BinaryManager.ytdlpRuntimeArgs());
        cmd.addAll(List.of(
            "--no-playlist", "--quiet",
            "--print", "title",
            "--print", "duration",
            "--print", "%(available_at)s",
            "--print", "urls",
            "-f", "bestaudio",
            url
        ));
        Process ytdlp = new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start();
        if (processTracker != null) processTracker.accept(ytdlp);
        try {
            String[] lines = new String(ytdlp.getInputStream().readAllBytes()).trim().split("\n");
            ytdlp.waitFor();

            String title    = lines.length > 0 && !lines[0].isBlank() ? lines[0].trim() : nameFromUrl(url);
            float  duration = 0f;
            if (lines.length > 1) {
                try { duration = Float.parseFloat(lines[1].trim()); } catch (NumberFormatException ignore) {}
            }
            long availableAtMs = 0L;
            if (lines.length > 2) {
                try { availableAtMs = Long.parseLong(lines[2].trim()) * 1000L; } catch (NumberFormatException ignore) {}
            }
            String streamUrl = lines.length > 3 ? lines[3].trim() : "";
            if (streamUrl.isEmpty()) throw new Exception("yt-dlp returned no stream URL");
            CachedEntry entry = new CachedEntry(streamUrl, title, duration, System.currentTimeMillis() + URL_TTL_MS,
                    availableAtMs);
            CACHE.put(url, entry);
            return entry;
        } finally {
            destroySilently(ytdlp);
            if (processTracker != null) processTracker.accept(null);
        }
    }

    /**
     * Sleeps until the site accepts the stream URL. YouTube refuses (HTTP 403) a stream opened before the
     * pre-roll ad it planned would have ended; yt-dlp reports that time as {@code available_at}.
     * Returns at once for a time already past, which is the usual case for a preloaded track.
     *
     * @throws InterruptedException if the thread is interrupted while waiting (stop or seek)
     */
    private static void waitUntilAvailable(long availableAtMs) throws InterruptedException {
        long waitMs = availableAtMs - System.currentTimeMillis();
        if (waitMs <= 0) return;
        LOGGER.info("Waiting {}s before the stream is available", String.format(Locale.ROOT, "%.1f", waitMs / 1000f));
        Thread.sleep(waitMs);
    }

    /** Forcibly kills p; null-safe. */
    private static void destroySilently(Process p) {
        if (p != null) p.destroyForcibly();
    }
}
