package vai.berlioz.client.music.loader;

import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import java.io.Closeable;
import java.util.function.Consumer;

/**
 * Base for players decoding a {@link AudioInputStream} (MP3/OGG) to 16-bit stereo PCM on the decode thread.
 * Subclasses provide the raw stream and the conversion to PCM; this class handles seeking and chunked feeding
 * of {@link OpenALStreamPlayer}.
 */
public abstract class PcmStreamPlayer extends OpenALStreamPlayer {

    protected PcmStreamPlayer(Consumer<String> onError) {
        super(onError);
    }

    /** Opens the encoded source stream; called on the decode thread. Implementations may set the track name. */
    protected abstract AudioInputStream openRawStream() throws Exception;

    /**
     * Wraps the raw stream into a PCM stream of the given format.
     *
     * @param pcmFormat target format, as built by {@link #toPcmFormat(AudioFormat)}
     * @param rawStream stream returned by {@link #openRawStream()}
     */
    protected abstract AudioInputStream convertToPcm(AudioFormat pcmFormat, AudioInputStream rawStream) throws Exception;

    /**
     * Opens the stream, publishes duration (when the frame length is known) and sample rate, then streams PCM
     * until the end or interruption. Both streams are closed on exit.
     */
    @Override
    protected final void decode(float seekSeconds) throws Exception {
        AudioInputStream rawStream = openRawStream();
        try {
            AudioFormat pcmFormat = toPcmFormat(rawStream.getFormat());
            long frameLen = rawStream.getFrameLength();
            float frameRate = rawStream.getFormat().getFrameRate();
            if (frameLen > 0 && frameRate > 0) setDuration(frameLen / frameRate);

            AudioInputStream pcmStream = convertToPcm(pcmFormat, rawStream);
            try {
                setSampleRate((int) pcmFormat.getSampleRate());
                LOGGER.info("Decoding started ({}Hz, {} channels).",
                    (int) pcmFormat.getSampleRate(), pcmFormat.getChannels());
                streamPcm(pcmStream, pcmFormat, seekSeconds);
            } finally {
                closeSilently(pcmStream);
            }
        } finally {
            closeSilently(rawStream);
        }
        LOGGER.info("Decoding finished.");
    }

    /** Seeks by reading and discarding PCM up to {@code seekSeconds}, then queues the rest in chunks. */
    private void streamPcm(AudioInputStream pcmStream, AudioFormat pcmFormat, float seekSeconds) throws Exception {
        if (seekSeconds > 0) {
            long toSkip = (long) (seekSeconds * pcmFormat.getSampleRate() * pcmFormat.getFrameSize());
            byte[] discardBuffer = new byte[CHUNK_SIZE];
            while (toSkip > 0 && !Thread.currentThread().isInterrupted()) {
                int bytesRead = pcmStream.read(discardBuffer, 0, (int) Math.min(discardBuffer.length, toSkip));
                if (bytesRead <= 0) break;
                toSkip -= bytesRead;
            }
        }

        byte[] buffer = new byte[CHUNK_SIZE];
        int bytesRead;
        while (!Thread.currentThread().isInterrupted() && (bytesRead = pcmStream.read(buffer)) != -1) {
            offerPcm(buffer, bytesRead);
        }
    }

    /** Returns the target format: signed 16-bit little-endian stereo PCM at the source's sample rate. */
    protected static AudioFormat toPcmFormat(AudioFormat source) {
        return new AudioFormat(AudioFormat.Encoding.PCM_SIGNED, source.getSampleRate(), 16, 2, 4, source.getSampleRate(), false);
    }

    /** Closes the resource, ignoring null and any exception. */
    protected static void closeSilently(Closeable c) {
        if (c != null) try { c.close(); } catch (Exception ignore) {}
    }
}
