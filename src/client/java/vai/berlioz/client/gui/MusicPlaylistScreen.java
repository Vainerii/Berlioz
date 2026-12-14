package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import vai.berlioz.client.music.loader.ExternalMusicManager;
import vai.berlioz.client.music.loader.Playlist;
import vai.berlioz.client.music.loader.PlaylistManager;
import vai.berlioz.client.music.loader.PlaylistPlayer;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * DJ page: hosts a {@link MusicPlaylistWidget} on the right edge and binds it to the {@link PlaylistPlayer}
 * and the shared {@link PlaylistManager} playlist.
 */
public class MusicPlaylistScreen extends SpruceScreen {

    /** Screen restored on close. */
    private final Screen parent;
    private MusicPlaylistWidget widget;

    public MusicPlaylistScreen(Screen parent) {
        super(Component.translatable("berlioz.playlist.title"));
        this.parent = parent;
    }

    /** Builds the widget from the player's radius and fade and wires its callbacks to the player and editor. */
    @Override
    protected void init() {
        super.init();
        int x = this.width - MusicPlaylistWidget.WIDTH;
        Playlist playlist = PlaylistManager.getInstance();
        PlaylistPlayer player = PlaylistPlayer.get();
        this.widget = new MusicPlaylistWidget(Position.of(x, 0), this.height, player.getRadius(), player.getFade());

        this.widget.setPlaylist(playlist);
        PlaylistEditor editor = new PlaylistEditor(this, PlaylistManager::getInstance,
                PlaylistEditor.UNLIMITED, "berlioz.playlist.clear.message",
                player::resetForNewPlaylist,
                url -> {
                    ExternalMusicManager.getInstance().preload(url);
                    BerliozClientNetwork.requestCache(url, player.getRadius());
                });
        this.widget.onAddToPlaylist = editor::submit;
        this.widget.onClearPlaylist = editor::askClear;
        this.widget.onSavePlaylist = editor::askSave;
        this.widget.onLoadPlaylist = editor::askLoad;
        this.widget.onPlayTrack = player::play;
        this.widget.onPlaybackChanged = state -> {
            switch (state) {
                case PLAYING -> player.resumeOrPlay();
                case PAUSED -> player.pause();
                case STOPPED -> player.stop();
                default -> { }
            }
        };
        this.widget.onPrevious = player::previous;
        this.widget.onNext = player::next;
        this.widget.onRandomChanged = player::setRandom;
        this.widget.onRepeatChanged = mode -> player.setRepeat(toPlayerRepeat(mode));
        this.widget.onRadiusChanged = player::setRadius;
        this.widget.onFadeChanged = player::setFade;
        this.widget.onSeek = seconds -> player.seek((float) seconds);

        this.addRenderableWidget(this.widget);
        this.addRenderableWidget(new MenuHeader(Position.of(0, 0), Component.translatable("berlioz.menu.dj"),
                (mx, my) -> BerliozMenu.open(this, this.parent, BerliozMenu.Page.DJ, mx, my, Runnable::run)));
    }

    /** Mirrors the player state (playback, random, repeat, current track) into the widget every tick. */
    @Override
    public void tick() {
        super.tick();
        if (this.widget == null) return;
        PlaylistPlayer player = PlaylistPlayer.get();
        this.widget.applyPlaybackState(toWidgetState(player));
        this.widget.applyRandom(player.isRandom());
        this.widget.applyRepeatMode(toWidgetRepeat(player.getRepeat()));
        this.widget.setCurrentTrackIndex(player.getCurrentIndex());
    }

    private static MusicPlaylistWidget.PlaybackState toWidgetState(PlaylistPlayer player) {
        if (player.isPlaying()) return MusicPlaylistWidget.PlaybackState.PLAYING;
        if (player.isPaused()) return MusicPlaylistWidget.PlaybackState.PAUSED;
        return MusicPlaylistWidget.PlaybackState.STOPPED;
    }

    private static MusicPlaylistWidget.RepeatMode toWidgetRepeat(PlaylistPlayer.Repeat repeat) {
        return switch (repeat) {
            case ALL -> MusicPlaylistWidget.RepeatMode.ALL;
            case ONE -> MusicPlaylistWidget.RepeatMode.ONE;
            case OFF -> MusicPlaylistWidget.RepeatMode.OFF;
        };
    }

    private static PlaylistPlayer.Repeat toPlayerRepeat(MusicPlaylistWidget.RepeatMode mode) {
        return switch (mode) {
            case ALL -> PlaylistPlayer.Repeat.ALL;
            case ONE -> PlaylistPlayer.Repeat.ONE;
            case OFF -> PlaylistPlayer.Repeat.OFF;
        };
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float deltaTracker) {
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape() && TrackListWidget.cancelActiveRename()) return true;
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    public MusicPlaylistWidget widget() {
        return this.widget;
    }
}
