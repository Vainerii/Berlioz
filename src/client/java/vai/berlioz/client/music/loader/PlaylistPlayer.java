package vai.berlioz.client.music.loader;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Random;
import java.util.function.Consumer;

/**
 * Singleton playlist sequencer: tracks the current entry, shuffle/repeat state and error streaks, and decides
 * which URL comes next. It does not play audio itself: it notifies callbacks ({@code onPlayStarted}, ...) that
 * the network layer uses to broadcast, and advances only when the server answers with a source-ended message
 * (see {@link #onSourceEnded(String)}).
 */
public final class PlaylistPlayer {

    /** Repeat mode: OFF stops after the last track, ALL loops the playlist, ONE loops the current track. */
    public enum Repeat { OFF, ALL, ONE }

    /** Maximum number of entries in the shuffle history used by {@link #previous()}. */
    private static final int MAX_HISTORY = 128;
    /** Number of upcoming tracks reported through {@code onUpcoming} for pre-caching. */
    private static final int PRELOAD_AHEAD = 3;

    private static final PlaylistPlayer INSTANCE = new PlaylistPlayer();

    private final Random rng = new Random();

    /** Shuffle: indices not yet played this cycle. */
    private final List<Integer> shuffleBag = new ArrayList<>();
    /** Playlist size the bag was built for; a mismatch triggers a rebuild. */
    private int shuffleBagSize = 0;
    /** Previously played indices, most recent first (stack), used by {@link #previous()} in random mode. */
    private final Deque<Integer> history = new ArrayDeque<>();

    /** Index of the current entry, -1 if none. Re-synced with the playlist by {@link #syncIndex()}. */
    private int currentIndex = -1;
    /** Current entry, used to follow it when the playlist is reordered. */
    private Playlist.Music currentMusic = null;
    /** URL last started, compared against the URL of the server's source-ended message. */
    private String currentUrl = "";
    private boolean random = false;
    private Repeat repeat = Repeat.OFF;
    private boolean playing = false;
    private boolean paused = false;
    /** Broadcast radius in blocks, at least 1. */
    private int radius = 3;
    /** Fade duration in seconds. */
    private float fade = 1f;
    /** Consecutive stream failures, used to stop instead of cycling endlessly through broken tracks. */
    private int consecutiveErrors = 0;

    /** Called with the URL when a track is selected to play. */
    public Consumer<String> onPlayStarted = _ -> { };
    /** Called when playback is paused. */
    public Runnable onPaused = () -> { };
    /** Called when playback resumes after a pause. */
    public Runnable onResumed = () -> { };
    /** Called when playback stops, by the user or because the playlist ended or kept failing. */
    public Runnable onStopped = () -> { };
    /** Called with the target position in seconds on {@link #seek(float)}. */
    public Consumer<Float> onSeek = _ -> { };
    /** Called when the track being heard ended or failed; the owner reports it to the server. */
    public Runnable onListenerTrackEnded = () -> { };
    /** Called with the URLs of the next tracks (up to {@code PRELOAD_AHEAD}) so they can be pre-cached. */
    public Consumer<List<String>> onUpcoming = _ -> { };

    private PlaylistPlayer() {
        ExternalMusicManager mgr = ExternalMusicManager.getInstance();
        mgr.onTrackFinished = this::autoAdvance;
        mgr.onTrackError = this::onTrackErrored;
    }

    public static PlaylistPlayer get() {
        return INSTANCE;
    }

    /** Returns the index of the current entry in the playlist, or -1. */
    public int getCurrentIndex() {
        syncIndex();
        return currentIndex;
    }

    /** Refreshes {@code currentIndex} from the position of {@code currentMusic}, which may have moved. */
    private void syncIndex() {
        if (currentMusic == null) return;
        int index = PlaylistManager.getInstance().indexOf(currentMusic);
        if (index >= 0) currentIndex = index;
    }

    public boolean isRandom() {
        return random;
    }

    public Repeat getRepeat() {
        return repeat;
    }

    /** Returns whether a track is playing and not paused. */
    public boolean isPlaying() {
        return playing && !paused;
    }

    public boolean isPaused() {
        return paused;
    }

    /** Enables or disables shuffle and discards the shuffle state. */
    public void setRandom(boolean enabled) {
        this.random = enabled;
        resetShuffle();
    }

    public void setRepeat(Repeat mode) {
        this.repeat = mode;
    }

    public int getRadius() {
        return radius;
    }

    /** Sets the radius in blocks, clamped to at least 1. */
    public void setRadius(int blocks) {
        this.radius = Math.max(1, blocks);
    }

    public float getFade() {
        return fade;
    }

    /** Sets the fade duration in seconds, clamped to at least 0. */
    public void setFade(float seconds) {
        this.fade = Math.max(0f, seconds);
    }

    /** Starts the entry at {@code index}, pushing the previous one to the history; ignored if out of range. */
    public void play(int index) {
        Playlist.Music music = PlaylistManager.getInstance().get(index);
        if (music == null) return;
        syncIndex();
        if (currentIndex >= 0 && currentIndex != index) pushHistory(currentIndex);
        shuffleBag.remove((Integer) index);
        this.currentIndex = index;
        this.currentMusic = music;
        startUrl(music.url());
    }

    /** Resumes if paused, does nothing if already playing, otherwise plays the current (or first) entry. */
    public void resumeOrPlay() {
        this.consecutiveErrors = 0;
        if (playing && !paused) return;
        if (paused) {
            this.paused = false;
            this.playing = true;
            this.onResumed.run();
            return;
        }
        syncIndex();
        play(Math.max(currentIndex, 0));
    }

    public void pause() {
        if (playing && !paused) {
            this.paused = true;
            this.onPaused.run();
        }
    }

    /** Stops playback and clears the shuffle state; fires {@code onStopped} only if it was active. */
    public void stop() {
        boolean wasActive = playing || paused;
        this.playing = false;
        this.paused = false;
        this.consecutiveErrors = 0;
        resetShuffle();
        if (wasActive) {
            this.onStopped.run();
        }
    }

    /** Silently resets playback state on disconnect: no callbacks, current entry kept. */
    public void resetOnDisconnect() {
        this.playing = false;
        this.paused = false;
        this.consecutiveErrors = 0;
        resetShuffle();
    }

    /** Stops playback and forgets the current entry, before another playlist is loaded. */
    public void resetForNewPlaylist() {
        stop();
        this.currentIndex = -1;
        this.currentMusic = null;
    }

    /**
     * Called when a track ended locally. Even the DJ only reports it: the server, which owns the broadcast
     * timeline, answers with SOURCE_ENDED. The playlist then advances exactly once, also when the DJ was
     * hearing something else (another broadcast has priority) and their own track never ended locally.
     */
    public void autoAdvance() {
        this.consecutiveErrors = 0;
        this.onListenerTrackEnded.run();
    }

    /**
     * Handles the server's SOURCE_ENDED for {@code url}: advances to the next track (or replays the current one
     * with {@link Repeat#ONE}), or stops at the end. Ignored if not playing or the URL is not the current one.
     */
    public void onSourceEnded(String url) {
        syncIndex();
        if (!playing || paused || !url.equals(currentUrl)) return;
        int index = (repeat == Repeat.ONE && currentIndex >= 0) ? currentIndex : nextIndex();
        if (index >= 0) {
            play(index);
        } else {
            this.playing = false;
            this.paused = false;
            this.onStopped.run();
        }
    }

    /**
     * Handles a stream error. When the heard track is not the DJ's own, or nothing is playing, it is reported
     * like an end. Otherwise skips to the next track, and stops once as many consecutive errors occurred
     * as the playlist has entries.
     */
    public void onTrackErrored() {
        syncIndex();
        if (isImposed() || !playing) {
            this.onListenerTrackEnded.run();
            return;
        }
        int n = PlaylistManager.getInstance().size();
        if (++consecutiveErrors >= Math.max(1, n)) {
            this.consecutiveErrors = 0;
            this.playing = false;
            this.paused = false;
            this.onStopped.run();
            return;
        }
        int index = nextIndex();
        if (index >= 0) {
            play(index);
        } else {
            this.playing = false;
            this.paused = false;
            this.onStopped.run();
        }
    }

    /** Requests a seek to {@code seconds} and clears the paused flag; ignored when not playing. */
    public void seek(float seconds) {
        if (!playing) return;
        this.paused = false;
        this.onSeek.accept(seconds);
    }

    /** Skips to the next track according to shuffle and repeat; does nothing if there is none. */
    public void next() {
        syncIndex();
        this.consecutiveErrors = 0;
        int index = nextIndex();
        if (index >= 0) play(index);
    }

    /**
     * Goes back: pops the shuffle history in random mode, otherwise plays the previous index
     * (wrapping only with {@link Repeat#ALL}).
     */
    public void previous() {
        syncIndex();
        this.consecutiveErrors = 0;
        if (random) {
            if (!history.isEmpty()) replay(history.pop());
            return;
        }
        int n = PlaylistManager.getInstance().size();
        if (n == 0) return;
        int prev = currentIndex - 1;
        if (prev < 0) {
            if (repeat != Repeat.ALL) return;
            prev = n - 1;
        }
        replay(prev);
    }

    /** Returns whether the music channel currently plays something other than this DJ's own bus. */
    private boolean isImposed() {
        return ExternalMusicManager.getInstance().currentBus() != MusicChannel.Bus.DJ;
    }

    /** Returns the alias of the current entry, "" if none or unset. */
    public String getCurrentAlias() {
        syncIndex();
        Playlist.Music music = PlaylistManager.getInstance().get(currentIndex);
        return music != null ? music.alias() : "";
    }

    /** Returns the known duration of the current track in seconds, 0 if not resolved yet. */
    public float getCurrentDuration() {
        syncIndex();
        Playlist.Music music = PlaylistManager.getInstance().get(currentIndex);
        return music != null ? music.duration() : 0f;
    }

    /** Returns whether {@code url} is the track currently playing (not paused). */
    public boolean isBroadcasting(String url) {
        return playing && !paused && url.equals(currentUrl);
    }

    /** Marks {@code url} as playing and fires {@code onPlayStarted} and {@code onUpcoming}. */
    private void startUrl(String url) {
        this.currentUrl = url;
        this.playing = true;
        this.paused = false;
        this.onPlayStarted.accept(url);
        this.onUpcoming.accept(peekUpcoming(PRELOAD_AHEAD));
    }

    /** Returns up to {@code n} URLs following the current track, without consuming the shuffle bag. */
    private List<String> peekUpcoming(int n) {
        List<String> out = new ArrayList<>();
        int size = PlaylistManager.getInstance().size();
        if (size == 0 || n <= 0 || repeat == Repeat.ONE) return out;
        if (random) {
            for (int i = 0; i < shuffleBag.size() && out.size() < n; i++) {
                addUrlAt(out, shuffleBag.get(i));
            }
            return out;
        }
        int idx = currentIndex;
        for (int k = 0; k < n && k < size; k++) {
            idx++;
            if (idx >= size) {
                if (repeat != Repeat.ALL) break;
                idx = 0;
            }
            addUrlAt(out, idx);
        }
        return out;
    }

    private void addUrlAt(List<String> out, int index) {
        Playlist.Music m = PlaylistManager.getInstance().get(index);
        if (m != null) out.add(m.url());
    }

    /** Plays {@code index} without touching the history or the shuffle bag. */
    private void replay(int index) {
        Playlist.Music music = PlaylistManager.getInstance().get(index);
        if (music == null) return;
        this.currentIndex = index;
        this.currentMusic = music;
        startUrl(music.url());
    }

    /** Returns the index to play next, or -1 if the playlist is over. */
    private int nextIndex() {
        int n = PlaylistManager.getInstance().size();
        if (n == 0) return -1;
        if (random) return nextShuffleIndex(n);
        int next = currentIndex + 1;
        if (next >= n) return repeat == Repeat.ALL ? 0 : -1;
        return next;
    }

    /** Pops the next shuffle index; rebuilds the bag if the size changed or, with repeat ALL, it is empty. */
    private int nextShuffleIndex(int n) {
        if (n == 1) return repeat == Repeat.ALL ? 0 : -1;
        if (shuffleBagSize != n) {
            rebuildShuffleBag(n);
        } else if (shuffleBag.isEmpty()) {
            if (repeat != Repeat.ALL) return -1;
            rebuildShuffleBag(n);
        }
        return shuffleBag.isEmpty() ? -1 : shuffleBag.removeFirst();
    }

    /** Refills the bag with every index but the current one, shuffled. */
    private void rebuildShuffleBag(int n) {
        shuffleBag.clear();
        for (int i = 0; i < n; i++) {
            if (i != currentIndex) {
                shuffleBag.add(i);
            }
        }
        Collections.shuffle(shuffleBag, rng);
        shuffleBagSize = n;
    }

    private void resetShuffle() {
        shuffleBag.clear();
        shuffleBagSize = 0;
        history.clear();
    }

    /** Pushes {@code index} on the history, dropping the oldest entries beyond {@code MAX_HISTORY}. */
    private void pushHistory(int index) {
        history.push(index);
        while (history.size() > MAX_HISTORY) {
            history.removeLast();
        }
    }
}
