package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import dev.lambdaurora.spruceui.widget.text.SpruceTextFieldWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import vai.berlioz.client.music.loader.ExternalMusicManager;
import vai.berlioz.client.music.loader.Playlist;

import java.util.function.Consumer;
import java.util.function.DoubleConsumer;
import java.util.function.IntConsumer;
import java.util.function.Predicate;

/**
 * Music player panel: transport buttons, random/repeat toggles, radius and fade spinners, seekable progress bar,
 * the current {@link Playlist} as a {@link TrackListWidget}, and a URL field with editor buttons.
 * <p>
 * The widget holds no playback logic. User actions are reported through the public {@code on*} callbacks, and the
 * owner pushes state back with the {@code apply*} methods, which update the UI without firing callbacks.
 * All sizes are in GUI units (pixels).
 */
public class MusicPlaylistWidget extends SpruceContainerWidget {
    /** Panel width in GUI units. */
    public static final int WIDTH = GuiStyle.PANEL_WIDTH;

    private static final int PADDING = GuiStyle.PADDING;
    private static final int BTN_SIZE = 18;
    private static final int BTN_GAP = 3;
    private static final int ROW_GAP = 4;
    private static final int RADIUS_ROW_H = 16;
    private static final int RADIUS_FIELD_W = 26;
    private static final int SPIN_BTN_W = 10;
    private static final int SPIN_ROW_GAP = 2;
    /** Fade increment applied by the spinner buttons, in seconds. */
    private static final float FADE_STEP = 0.5f;
    /** Maximum fade duration, in seconds. */
    private static final float FADE_MAX = 30f;
    private static final int ADD_BTN_H = GuiStyle.ADD_BUTTON_H;
    private static final int URL_FIELD_H = GuiStyle.URL_FIELD_H;
    private static final float TEXT_SCALE = GuiStyle.TEXT_SCALE;
    /** Height of the seek rail in the player bar. */
    private static final int SEEK_RAIL_H = 5;



    /** Playback state shown by the play/pause/stop buttons. */
    public enum PlaybackState { PLAYING, PAUSED, STOPPED }

    /** Repeat setting: none, whole playlist, or single track. */
    public enum RepeatMode { OFF, ALL, ONE }

    private final ToggleButton previousBtn;
    private final ToggleButton playBtn;
    private final ToggleButton pauseBtn;
    private final ToggleButton stopBtn;
    private final ToggleButton nextBtn;
    private final ToggleButton randomBtn;
    private final ToggleButton repeatAllBtn;
    private final ToggleButton repeatOneBtn;
    private final SpruceTextFieldWidget radiusField;
    private final SpruceTextFieldWidget fadeField;
    private final SpruceTextFieldWidget urlField;
    private final TrackListWidget playlistView;
    private final PlayerBar playerBar;

    private PlaybackState playbackState = PlaybackState.STOPPED;
    private RepeatMode repeatMode = RepeatMode.OFF;
    private boolean randomEnabled = false;
    /** Current radius value, always at least 1. */
    private int radiusValue = 3;
    /** Current fade duration in seconds, within 0..{@link #FADE_MAX}. */
    private float fadeValue = 1f;
    /** Set while the code updates a text field, so its changed listener does not fire callbacks. */
    private boolean suppressFieldListener = false;

    /** Fired when the user presses play, pause or stop. */
    public Consumer<PlaybackState> onPlaybackChanged = _ -> { };
    /** Fired when the user toggles a repeat button. */
    public Consumer<RepeatMode> onRepeatChanged = _ -> { };
    /** Fired when the user toggles the random button. */
    public Consumer<Boolean> onRandomChanged = _ -> { };
    /** Fired with the new radius (at least 1) when the user edits it. */
    public IntConsumer onRadiusChanged = _ -> { };
    /** Fired with the new fade duration in seconds when the user edits it. */
    public Consumer<Float> onFadeChanged = _ -> { };
    /** Fired when the user presses the previous-track button. */
    public Runnable onPrevious = () -> { };
    /** Fired when the user presses the next-track button. */
    public Runnable onNext = () -> { };
    /** Fired with the trimmed, non-empty URL text when the user submits the URL field. */
    public Consumer<String> onAddToPlaylist = _ -> { };
    /** Fired when the user presses the clear button of the editor row. */
    public Runnable onClearPlaylist = () -> { };
    /** Fired with the playlist index when the user presses a track's play button. */
    public IntConsumer onPlayTrack = _ -> { };
    /** Fired with the target position in seconds when the user clicks the seek rail. */
    public DoubleConsumer onSeek = _ -> { };

    /** Fired when the user presses the save button of the editor row. */
    public Runnable onSavePlaylist = () -> { };
    /** Fired when the user presses the load button of the editor row. */
    public Runnable onLoadPlaylist = () -> { };

    /**
     * Builds the panel and lays out all children.
     *
     * @param height panel height in GUI units; the track list takes the space left between the player bar and the
     *               URL field
     * @param initialRadius initial radius, clamped to at least 1
     * @param initialFade initial fade in seconds, clamped to 0..30
     */
    public MusicPlaylistWidget(Position position, int height, int initialRadius, float initialFade) {
        super(position, WIDTH, height);
        this.radiusValue = Math.max(1, initialRadius);
        this.fadeValue = Math.max(0f, Math.min(FADE_MAX, initialFade));

        this.setBackground(new SimpleColorBackground(GuiStyle.PANEL_BG));
        this.setBorder(new SimpleBorder(1, GuiStyle.PANEL_BORDER));

        int row1StartX = (WIDTH - (BTN_SIZE * 5 + BTN_GAP * 4)) / 2;
        int row1Y = PADDING;
        this.previousBtn = new ToggleButton(
                Position.of(this, row1StartX, row1Y), BTN_SIZE, GuiIcon.PREVIOUS);
        this.playBtn = new ToggleButton(
                Position.of(this, row1StartX + (BTN_SIZE + BTN_GAP), row1Y), BTN_SIZE, GuiIcon.PLAY);
        this.pauseBtn = new ToggleButton(
                Position.of(this, row1StartX + (BTN_SIZE + BTN_GAP) * 2, row1Y), BTN_SIZE, GuiIcon.PAUSE);
        this.stopBtn = new ToggleButton(
                Position.of(this, row1StartX + (BTN_SIZE + BTN_GAP) * 3, row1Y), BTN_SIZE, GuiIcon.STOP);
        this.nextBtn = new ToggleButton(
                Position.of(this, row1StartX + (BTN_SIZE + BTN_GAP) * 4, row1Y), BTN_SIZE, GuiIcon.NEXT);
        this.previousBtn.onClick = () -> this.onPrevious.run();
        this.playBtn.onClick = () -> setPlaybackState(PlaybackState.PLAYING);
        this.pauseBtn.onClick = () -> setPlaybackState(PlaybackState.PAUSED);
        this.stopBtn.onClick = () -> setPlaybackState(PlaybackState.STOPPED);
        this.nextBtn.onClick = () -> this.onNext.run();
        this.stopBtn.checked = true;
        this.addChild(this.previousBtn);
        this.addChild(this.playBtn);
        this.addChild(this.pauseBtn);
        this.addChild(this.stopBtn);
        this.addChild(this.nextBtn);

        int row2StartX = (WIDTH - (BTN_SIZE * 3 + BTN_GAP * 2)) / 2;
        int row2Y = row1Y + BTN_SIZE + ROW_GAP;
        this.randomBtn = new ToggleButton(
                Position.of(this, row2StartX, row2Y), BTN_SIZE, GuiIcon.RANDOM);
        this.repeatAllBtn = new ToggleButton(
                Position.of(this, row2StartX + BTN_SIZE + BTN_GAP, row2Y), BTN_SIZE, GuiIcon.REPEAT);
        this.repeatOneBtn = new ToggleButton(
                Position.of(this, row2StartX + (BTN_SIZE + BTN_GAP) * 2, row2Y), BTN_SIZE, GuiIcon.REPEAT_ONE);
        this.randomBtn.onClick = () -> setRandom(!this.randomEnabled);
        this.repeatAllBtn.onClick = () -> setRepeatMode(
                this.repeatMode == RepeatMode.ALL ? RepeatMode.OFF : RepeatMode.ALL);
        this.repeatOneBtn.onClick = () -> setRepeatMode(
                this.repeatMode == RepeatMode.ONE ? RepeatMode.OFF : RepeatMode.ONE);
        this.randomBtn.tooltip = Component.translatable("berlioz.tip.random");
        this.addChild(this.randomBtn);
        this.repeatAllBtn.tooltip = Component.translatable("berlioz.tip.repeat");
        this.addChild(this.repeatAllBtn);
        this.repeatOneBtn.tooltip = Component.translatable("berlioz.tip.repeatOne");
        this.addChild(this.repeatOneBtn);

        int row3Y = row2Y + BTN_SIZE + ROW_GAP * 2;
        Font font = Minecraft.getInstance().font;
        Component radiusText = Component.translatable("berlioz.playlist.radius");
        Component fadeText = Component.translatable("berlioz.playlist.fade");
        int labelW = (int) Math.ceil(Math.max(font.width(radiusText), font.width(fadeText)) * TEXT_SCALE) + 3;
        int spinRowW = labelW + RADIUS_FIELD_W + SPIN_BTN_W;
        int spinRowX = (WIDTH - spinRowW) / 2;

        this.radiusField = addSpinRow(spinRowX, row3Y, labelW, radiusText,
                Integer.toString(this.radiusValue), s -> s.isEmpty() || s.matches("[1-9][0-9]*"),
                s -> {
                    int v = Integer.parseInt(s);
                    if (v >= 1 && v != this.radiusValue) {
                        this.radiusValue = v;
                        this.onRadiusChanged.accept(v);
                    }
                },
                () -> setRadius(this.radiusValue + 1), () -> setRadius(this.radiusValue - 1));

        int fadeRowY = row3Y + RADIUS_ROW_H + SPIN_ROW_GAP;
        this.fadeField = addSpinRow(spinRowX, fadeRowY, labelW, fadeText,
                MusicPlaylistWidget.formatFade(this.fadeValue), s -> s.isEmpty() || s.matches("\\d{0,2}([.,]\\d?)?"),
                s -> {
                    float v = Float.parseFloat(s.replace(',', '.'));
                    if (v <= FADE_MAX && v != this.fadeValue) {
                        this.fadeValue = v;
                        this.onFadeChanged.accept(v);
                    }
                },
                () -> setFade(this.fadeValue + FADE_STEP), () -> setFade(this.fadeValue - FADE_STEP));

        int textH = (int) Math.ceil(font.lineHeight * TEXT_SCALE);
        int playerY = fadeRowY + RADIUS_ROW_H + ROW_GAP;
        int playerH = textH + 2 + SEEK_RAIL_H + 2 + textH;
        this.playerBar = new PlayerBar(
                Position.of(this, PADDING, playerY), WIDTH - PADDING * 2, playerH);
        this.addChild(this.playerBar);

        int addBtnY = height - PADDING - ADD_BTN_H;
        int urlFieldY = addBtnY - 2 - URL_FIELD_H;
        int listY = playerY + playerH + ROW_GAP;
        int listH = Math.max(0, urlFieldY - ROW_GAP - listY);
        this.playlistView = new TrackListWidget(
                Position.of(this, PADDING, listY),
                WIDTH - PADDING * 2, listH, true);
        this.playlistView.onPlay = index -> this.onPlayTrack.accept(index);
        this.addChild(this.playlistView);

        this.urlField = new FontTextField(
                Position.of(this, PADDING, urlFieldY),
                WIDTH - PADDING * 2, URL_FIELD_H, Component.literal("URL"));
        this.addChild(this.urlField);

        EditorRow.add(this, PADDING, addBtnY, WIDTH - PADDING * 2, ADD_BTN_H, this::submitUrl,
                () -> this.onClearPlaylist.run(), () -> this.onSavePlaylist.run(), () -> this.onLoadPlaylist.run());
    }

    /**
     * Adds a row made of a label, a numeric text field and a +/- spinner pair.
     *
     * @param x row left edge, relative to this panel
     * @param y row top edge, relative to this panel
     * @param labelW label width in GUI units
     * @param filter restricts what the field accepts while typing
     * @param onValidText called with each non-empty text change; a {@link NumberFormatException} is ignored
     * @param onInc called when the "+" button is pressed
     * @param onDec called when the "-" button is pressed
     * @return the created text field
     */
    private SpruceTextFieldWidget addSpinRow(int x, int y, int labelW, Component label, String initial,
            Predicate<String> filter, Consumer<String> onValidText, Runnable onInc, Runnable onDec) {
        Font font = Minecraft.getInstance().font;
        int labelY = y + Math.round((RADIUS_ROW_H - font.lineHeight * TEXT_SCALE) / 2f);
        this.addChild(new ScaledLabel(Position.of(this, x, labelY), labelW, label));

        int fieldX = x + labelW;
        SpruceTextFieldWidget field = new FontTextField(
                Position.of(this, fieldX, y), RADIUS_FIELD_W, RADIUS_ROW_H, label);
        field.setText(initial);
        field.setTextPredicate(filter);
        field.setChangedListener(s -> {
            if (this.suppressFieldListener || s.isEmpty()) return;
            try {
                onValidText.accept(s);
            } catch (NumberFormatException ignored) { }
        });
        this.addChild(field);

        int spinX = fieldX + RADIUS_FIELD_W;
        int halfH = RADIUS_ROW_H / 2;
        SpinButton incBtn = new SpinButton(Position.of(this, spinX, y), SPIN_BTN_W, halfH, '+');
        SpinButton decBtn = new SpinButton(
                Position.of(this, spinX, y + halfH), SPIN_BTN_W, RADIUS_ROW_H - halfH, '-');
        incBtn.onClick = onInc;
        decBtn.onClick = onDec;
        this.addChild(incBtn);
        this.addChild(decBtn);
        return field;
    }

    /** Formats a fade duration, omitting the decimal part when it is a whole number. */
    private static String formatFade(float seconds) {
        return seconds == Math.floor(seconds) ? Integer.toString((int) seconds) : Float.toString(seconds);
    }

    /** Sends the trimmed URL field text to {@link #onAddToPlaylist} and clears the field; ignores blank text. */
    private void submitUrl() {
        String url = this.urlField.getText().trim();
        if (url.isEmpty()) {
            return;
        }
        this.onAddToPlaylist.accept(url);
        this.urlField.setText("");
    }

    /** Displays the given playlist and resets the list scroll position. */
    public void setPlaylist(Playlist playlist) {
        this.playlistView.setPlaylist(playlist);
    }

    /** Highlights the playing track and scrolls it into view; a negative index means no current track. */
    public void setCurrentTrackIndex(int index) {
        this.playlistView.setCurrentIndex(index);
    }

    public PlaybackState getPlaybackState() { return this.playbackState; }

    public RepeatMode getRepeatMode() { return this.repeatMode; }

    public boolean isRandomEnabled() { return this.randomEnabled; }

    public int getRadius() { return this.radiusValue; }

    public float getFade() { return this.fadeValue; }

    /** Applies the state from a user click, then fires {@link #onPlaybackChanged}. */
    private void setPlaybackState(PlaybackState state) {
        applyPlaybackState(state);
        this.onPlaybackChanged.accept(state);
    }

    /** Updates the state and button highlights without firing {@link #onPlaybackChanged}. */
    public void applyPlaybackState(PlaybackState state) {
        this.playbackState = state;
        this.playBtn.checked = state == PlaybackState.PLAYING;
        this.pauseBtn.checked = state == PlaybackState.PAUSED;
        this.stopBtn.checked = state == PlaybackState.STOPPED;
    }

    /** Applies the mode from a user click, then fires {@link #onRepeatChanged}. */
    private void setRepeatMode(RepeatMode mode) {
        applyRepeatMode(mode);
        this.onRepeatChanged.accept(mode);
    }

    /** Updates the mode and button highlights without firing {@link #onRepeatChanged}. */
    public void applyRepeatMode(RepeatMode mode) {
        this.repeatMode = mode;
        this.repeatAllBtn.checked = mode == RepeatMode.ALL;
        this.repeatOneBtn.checked = mode == RepeatMode.ONE;
    }

    /** Applies the flag from a user click, then fires {@link #onRandomChanged}. */
    private void setRandom(boolean enabled) {
        applyRandom(enabled);
        this.onRandomChanged.accept(enabled);
    }

    /** Updates the random flag and button highlight without firing {@link #onRandomChanged}. */
    public void applyRandom(boolean enabled) {
        this.randomEnabled = enabled;
        this.randomBtn.checked = enabled;
    }

    /** Clamps to at least 1, refreshes the text field and fires {@link #onRadiusChanged} if the value changed. */
    private void setRadius(int newValue) {
        int clamped = Math.max(1, newValue);
        if (clamped == this.radiusValue) return;
        this.radiusValue = clamped;
        this.suppressFieldListener = true;
        this.radiusField.setText(Integer.toString(clamped));
        this.suppressFieldListener = false;
        this.onRadiusChanged.accept(clamped);
    }

    /** Clamps to 0..{@link #FADE_MAX}, refreshes the text field and fires {@link #onFadeChanged} if changed. */
    private void setFade(float newValue) {
        float clamped = Math.max(0f, Math.min(FADE_MAX, newValue));
        if (clamped == this.fadeValue) return;
        this.fadeValue = clamped;
        this.suppressFieldListener = true;
        this.fadeField.setText(MusicPlaylistWidget.formatFade(clamped));
        this.suppressFieldListener = false;
        this.onFadeChanged.accept(clamped);
    }

    /** Square icon button that is drawn highlighted while {@link #checked}. */
    private static final class ToggleButton extends AbstractSpruceWidget {
        private final GuiIcon icon;
        /** Hover tooltip, or null for none. */
        Component tooltip;
        /** Whether the button is drawn in its active (accent) state. */
        boolean checked = false;
        Runnable onClick = () -> { };

        ToggleButton(Position position, int size, GuiIcon icon) {
            super(position);
            this.width = size;
            this.height = size;
            this.icon = icon;
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            this.onClick.run();
            return true;
        }

        /** Draws a bordered square (accent fill and white border when checked), the icon, and the hover tooltip. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();

            int bg =this.checked ? GuiStyle.ACCENT : GuiStyle.BTN_BG;
            int border = this.checked ? 0xffffffff : GuiStyle.BTN_BORDER;
            g.fill(x, y, x + w, y + h, bg);
            g.fill(x, y, x + w, y + 1, border);
            g.fill(x, y + h - 1, x + w, y + h, border);
            g.fill(x, y, x + 1, y + h, border);
            g.fill(x + w - 1, y, x + w, y + h, border);

            this.icon.draw(g, x, y, w, h);
            if (this.tooltip != null && HoverTip.inside(mx, my, x, y, w, h)) {
                HoverTip.show(g, this, "", this.tooltip, mx, my);
            }
        }
    }

    /** Small "+" or "-" button of a spinner row; its text is drawn at 0.6 scale. */
    private static final class SpinButton extends AbstractSpruceWidget {
        private final String label;
        /** Hover tooltip, or null for none. */
        Component tooltip;
        Runnable onClick = () -> { };

        SpinButton(Position position, int w, int h, char label) {
            super(position);
            this.width = w;
            this.height = h;
            this.label = String.valueOf(label);
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            this.onClick.run();
            return true;
        }

        /** Draws a bordered button with its centered character at 0.6 scale, and the hover tooltip. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.BTN_BG);
            g.fill(x, y, x + w, y + 1, GuiStyle.BTN_BORDER);
            g.fill(x, y + h - 1, x + w, y + h, GuiStyle.BTN_BORDER);
            g.fill(x, y, x + 1, y + h, GuiStyle.BTN_BORDER);
            g.fill(x + w - 1, y, x + w, y + h, GuiStyle.BTN_BORDER);

            Font font = Minecraft.getInstance().font;
            float scale = 0.6f;
            int textW = font.width(this.label);
            float drawX = x + (w - textW * scale) / 2f;
            float drawY = y + (h - font.lineHeight * scale) / 2f;
            g.pose().pushMatrix();
            g.pose().translate(drawX, drawY);
            g.pose().scale(scale, scale);
            g.text(font, this.label, 0, 0, 0xffeeeeee, false);
            g.pose().popMatrix();
            if (this.tooltip != null && HoverTip.inside(mx, my, x, y, w, h)) {
                HoverTip.show(g, this, "", this.tooltip, mx, my);
            }
        }
    }

    /** Non-interactive text label drawn at {@link GuiStyle#TEXT_SCALE} with the GUI font. */
    private static final class ScaledLabel extends AbstractSpruceWidget {
        private final Component text;

        ScaledLabel(Position position, int w, Component text) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * TEXT_SCALE);
            this.text = text.copy().withStyle(s -> s.withFont(GuiStyle.font()));
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            g.pose().pushMatrix();
            g.pose().translate(this.getX(), this.getY());
            g.pose().scale(TEXT_SCALE, TEXT_SCALE);
            g.text(font, this.text, 0, 0, 0xffeeeeee, false);
            g.pose().popMatrix();
        }
    }

    /**
     * Track title, seek rail and elapsed/remaining times, read live from {@link ExternalMusicManager} on every
     * render. A click on the rail fires {@link MusicPlaylistWidget#onSeek}.
     */
    private final class PlayerBar extends AbstractSpruceWidget {
        /** Track duration in seconds captured at the last render; 0 when unknown (seeking disabled). */
        private float totalSeconds = 0f;

        PlayerBar(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            if (this.totalSeconds <= 0f) return false;
            int railTop = this.getY() + (int) Math.ceil(Minecraft.getInstance().font.lineHeight * TEXT_SCALE) + 2;
            if (event.y() < railTop) return false;
            double frac = Math.max(0.0, Math.min(1.0, (event.x() - this.getX()) / (double) this.getWidth()));
            MusicPlaylistWidget.this.onSeek.accept(frac * this.totalSeconds);
            return true;
        }

        /**
         * Draws the track name (fitted, or the default name when empty), the seek rail with its progress fill and
         * handle, and the elapsed time (left) and remaining time (right, "--:--" when the duration is unknown).
         * Also caches the current duration for click handling.
         */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            ExternalMusicManager emm = ExternalMusicManager.getInstance();
            float elapsed = emm.getTime();
            float total = emm.getDuration();
            this.totalSeconds = total;
            String name = emm.getTrackName();

            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            Font font = Minecraft.getInstance().font;
            int textH = (int) Math.ceil(font.lineHeight * TEXT_SCALE);

            String shownName = name.isEmpty()
                    ? Component.translatable("berlioz.player.defaultName").getString() : name;
            TextFit.draw(g, font, shownName, Style.EMPTY.withFont(GuiStyle.font()), x, y, w,
                    TEXT_SCALE, GuiStyle.TEXT, false, mx, my);

            int railY = y + textH + 2;
            g.fill(x, railY, x + w, railY + SEEK_RAIL_H, GuiStyle.PANEL_BORDER);
            double frac = total > 0 ? Math.max(0.0, Math.min(1.0, elapsed / total)) : 0.0;
            int filled = (int) (w * frac);
            g.fill(x, railY, x + filled, railY + SEEK_RAIL_H, GuiStyle.PROGRESS);
            if (total > 0 && filled < w) {
                g.fill(x + filled - 1, railY - 2, x + filled + 2, railY + SEEK_RAIL_H + 2, 0xffffffff);
            }

            int timesY = railY + SEEK_RAIL_H + 2;
            MusicPlaylistWidget.drawScaledText(g, font, GuiStyle.formatTime((long) elapsed),
                    x, timesY, false);
            String remaining = total > 0 ? "-" + GuiStyle.formatTime((long) (total - elapsed))
                    : "--:--";
            MusicPlaylistWidget.drawScaledText(g, font, remaining, x + w, timesY, true);
        }
    }

    /** Draws dim text at {@link #TEXT_SCALE}; when right-aligned, {@code x} is the right edge. */
    private static void drawScaledText(SpruceGuiGraphics g, Font font, String text,
                                       int x, int y, boolean rightAlign) {
        Component c = Component.literal(text).withStyle(s -> s.withFont(GuiStyle.font()));
        int drawX = rightAlign ? x - (int) Math.ceil(font.width(c) * TEXT_SCALE) : x;
        g.pose().pushMatrix();
        g.pose().translate(drawX, y);
        g.pose().scale(TEXT_SCALE, TEXT_SCALE);
        g.text(font, c, 0, 0, GuiStyle.TEXT_DIM, false);
        g.pose().popMatrix();
    }

}
