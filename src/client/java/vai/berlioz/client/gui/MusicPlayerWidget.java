package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.SpruceTextAlignment;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.screens.ConfirmLinkScreen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import net.minecraft.util.Mth;
import net.minecraft.util.Util;
import vai.berlioz.client.config.BerliozConfig;
import vai.berlioz.client.music.loader.ExternalMusicManager;

import java.util.function.DoubleConsumer;

/**
 * HUD / screen widget showing the current external track: link button, scrolling title, mute button,
 * volume slider and (in the complete style) elapsed time, progress bar and remaining time.
 * <p>
 * The layout is fixed at construction time for a given {@link BerliozConfig.Style}; the content is refreshed
 * by {@link #tick()}. All state is read from {@link ExternalMusicManager}.
 */
public class MusicPlayerWidget extends SpruceContainerWidget {
    /** Widget size of the complete style, in GUI pixels. */
    private static final int COMPLETE_WIDTH = 170;
    private static final int COMPLETE_HEIGHT = 30;
    /** Widget size of the minimal style (single row), in GUI pixels. */
    private static final int MINIMAL_WIDTH = 120;
    private static final int MINIMAL_HEIGHT = 14;
    private static final float TEXT_SCALE = 1f;
    /** Inner margin between the widget border and its content, in GUI pixels. */
    private static final int PADDING = 4;
    /** Thickness of the vertical volume slider (complete style), in GUI pixels. */
    private static final int VOLUME_WIDTH = 5;
    /** Length of the horizontal volume slider (minimal style), in GUI pixels. */
    private static final int MINIMAL_SLIDER_W = 40;

    /** Number of calls to {@link #tick()} between two content refreshes. */
    private static final int REFRESH_TICK_DELAY = 5;

    /** Horizontal gap between the icon buttons and the title, in GUI pixels. */
    private static final int LINK_GAP = 2;
    /** Vertical gap between the title row and the time row, in GUI pixels. */
    private static final int ROW_GAP = 3;
    /** Horizontal gap between the time labels and the progress bar, in GUI pixels. */
    private static final int TIME_GAP = 3;
    /** Side of the square icon buttons, in GUI pixels. */
    private static final int ICON_BOX = 10;

    private final ScaledLabel nameLabel;
    private final LinkButton linkButton;
    private final MuteButton muteButton;
    private final VolumeSlider volumeSlider;
    /** Null in the minimal style, as are {@link #elapsedLabel} and {@link #remainingLabel}. */
    private final ProgressBar progressBar;
    private final ScaledLabel elapsedLabel;
    private final ScaledLabel remainingLabel;
    private String lastTrackName = null;
    /** Total width available to the time row (labels and bar), in GUI pixels. */
    private int timeRowWidth = 0;
    /** Time format (digits only) the time row was last laid out for; avoids re-measuring text every refresh. */
    private String timeRowPattern = null;
    private int tickCounter = REFRESH_TICK_DELAY;

    /** Returns the widget width for the given style, in GUI pixels. */
    public static int widthFor(BerliozConfig.Style style) {
        return style == BerliozConfig.Style.MINIMAL ? MINIMAL_WIDTH : COMPLETE_WIDTH;
    }

    /** Returns the widget height for the given style, in GUI pixels. */
    public static int heightFor(BerliozConfig.Style style) {
        return style == BerliozConfig.Style.MINIMAL ? MINIMAL_HEIGHT : COMPLETE_HEIGHT;
    }

    /**
     * Builds the widget and lays out its children for the given style.
     * Initializes the volume slider from the current gain of {@link ExternalMusicManager} and runs a first
     * {@link #tick()}.
     *
     * @param position top-left corner on screen
     */
    public MusicPlayerWidget(Position position, BerliozConfig.Style style) {
        super(position, widthFor(style), heightFor(style));

        this.setBackground(new SimpleColorBackground(0xcc1e1e1e));
        this.setBorder(new SimpleBorder(1, 0xff808080));

        int width = this.getWidth();
        int height = this.getHeight();
        int textHeight = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * TEXT_SCALE);
        Component defaultName = Component.translatable("berlioz.player.defaultName");

        int linkSize = ICON_BOX;
        int iconShift = -1;
        int iconY = PADDING + iconShift;
        int nameX = PADDING + linkSize + LINK_GAP;

        if (style == BerliozConfig.Style.MINIMAL) {
            this.linkButton = new LinkButton(
                    Position.of(this, PADDING, (height - textHeight) / 2 + iconShift), linkSize);
            this.addChild(this.linkButton);

            int muteSize = ICON_BOX;
            int contentWidth = width - MINIMAL_SLIDER_W - PADDING * 3 - linkSize - LINK_GAP
                    - muteSize - LINK_GAP;
            this.nameLabel = new ScaledLabel(
                    Position.of(this, nameX, (height - textHeight) / 2),
                    contentWidth, textHeight, TEXT_SCALE, SpruceTextAlignment.LEFT, defaultName);
            this.nameLabel.marquee = true;
            this.addChild(this.nameLabel);

            this.muteButton = new MuteButton(
                    Position.of(this, width - PADDING - muteSize, (height - textHeight) / 2 + iconShift), muteSize);

            int sliderH = 4;
            int sliderX = width - PADDING - muteSize - LINK_GAP - MINIMAL_SLIDER_W;
            this.volumeSlider = new VolumeSlider(
                    Position.of(this, sliderX, (height - sliderH) / 2),
                    MINIMAL_SLIDER_W, sliderH, true);

            this.progressBar = null;
            this.elapsedLabel = null;
            this.remainingLabel = null;
        } else {
            int contentWidth = width - VOLUME_WIDTH - PADDING * 3;
            this.linkButton = new LinkButton(Position.of(this, PADDING, iconY), linkSize);
            this.addChild(this.linkButton);

            int muteSize = ICON_BOX;
            this.nameLabel = new ScaledLabel(
                    Position.of(this, nameX, PADDING),
                    contentWidth - linkSize - LINK_GAP - muteSize - LINK_GAP, textHeight, TEXT_SCALE,
                    SpruceTextAlignment.LEFT, defaultName);
            this.nameLabel.marquee = true;
            this.addChild(this.nameLabel);

            this.muteButton = new MuteButton(
                    Position.of(this, PADDING + contentWidth - muteSize, iconY), muteSize);

            int rowY = PADDING + ICON_BOX + ROW_GAP;
            this.timeRowWidth = contentWidth;
            this.elapsedLabel = new ScaledLabel(
                    Position.of(this, PADDING, rowY), 0, textHeight, TEXT_SCALE,
                    SpruceTextAlignment.LEFT, Component.literal(formatTime(0)));
            this.remainingLabel = new ScaledLabel(
                    Position.of(this, PADDING, rowY), 0, textHeight, TEXT_SCALE,
                    SpruceTextAlignment.RIGHT, Component.literal("--:--"));

            int progressHeight = 2;
            this.progressBar = new ProgressBar(
                    Position.of(this, PADDING, rowY + (textHeight - progressHeight) / 2), 0, progressHeight);
            this.layoutTimeRow(0f);
            this.addChild(this.progressBar);
            this.addChild(this.elapsedLabel);
            this.addChild(this.remainingLabel);

            this.volumeSlider = new VolumeSlider(
                    Position.of(this, width - PADDING - VOLUME_WIDTH, PADDING),
                    VOLUME_WIDTH, height - PADDING * 2, false);
        }

        this.volumeSlider.setValue(gainToSlider(ExternalMusicManager.getInstance().getSliderGain()));
        this.volumeSlider.listener = v -> {
            ExternalMusicManager emm = ExternalMusicManager.getInstance();
            emm.setSliderGain(sliderToGain(v));
            emm.setMuted(false);
        };
        this.addChild(this.volumeSlider);
        this.addChild(this.muteButton);
        this.tick();
    }

    /**
     * Refreshes time labels, progress bar and track title from {@link ExternalMusicManager}.
     * Called every client tick but only acts every {@value #REFRESH_TICK_DELAY} calls.
     * When the duration is unknown (0 or less) the remaining time shows "--:--" and the bar is empty.
     */
    public void tick() {
        if (++tickCounter < REFRESH_TICK_DELAY) return;
        tickCounter = 0;

        ExternalMusicManager emm = ExternalMusicManager.getInstance();
        float elapsed = emm.getTime();
        float total = emm.getDuration();
        if (this.progressBar != null) this.layoutTimeRow(total);
        if (this.elapsedLabel != null) {
            this.elapsedLabel.setText(Component.literal(formatTime((long) elapsed)));
        }
        if (total > 0) {
            if (this.remainingLabel != null) {
                this.remainingLabel.setText(Component.literal("-" + formatTime((long) (total - elapsed))));
            }
            if (this.progressBar != null) this.progressBar.setValue(elapsed / total);
        } else {
            if (this.remainingLabel != null) this.remainingLabel.setText(Component.literal("--:--"));
            if (this.progressBar != null) this.progressBar.setValue(0.0);
        }
        String name = emm.getTrackName();
        if (!name.equals(this.lastTrackName)) {
            this.lastTrackName = name;
            this.nameLabel.setText(name.isEmpty()
                    ? Component.translatable("berlioz.player.defaultName")
                    : Component.literal(name));
        }
    }

    /**
     * Sizes and positions the elapsed label, remaining label and progress bar of the time row.
     * Label widths are measured with the widest digit so the layout does not jitter while digits change; it is
     * only recomputed when the digit pattern of {@code total} (in seconds) changes.
     */
    private void layoutTimeRow(float total) {
        String pattern = total > 0 ? formatTime((long) total) : "0:00";
        if (pattern.equals(this.timeRowPattern)) return;
        this.timeRowPattern = pattern;
        Font font = Minecraft.getInstance().font;
        char widestDigit = '0';
        for (char c = '0'; c <= '9'; c++) {
            if (textWidth(font, String.valueOf(c)) > textWidth(font, String.valueOf(widestDigit))) widestDigit = c;
        }
        String mask = pattern.replaceAll("[0-9]", String.valueOf(widestDigit));
        int elapsedW = textWidth(font, mask) + 1;
        int remainingW = Math.max(textWidth(font, "-" + mask), textWidth(font, "--:--")) + 1;
        this.elapsedLabel.setWidth(elapsedW);
        this.remainingLabel.setWidth(remainingW);
        this.remainingLabel.getPosition().setRelativeX(PADDING + this.timeRowWidth - remainingW);
        this.progressBar.getPosition().setRelativeX(PADDING + elapsedW + TIME_GAP);
        this.progressBar.setWidth(this.timeRowWidth - elapsedW - remainingW - TIME_GAP * 2);
    }

    /** Returns the rendered width of {@code s} in the GUI font at {@link #TEXT_SCALE}, in GUI pixels. */
    private static int textWidth(Font font, String s) {
        Component c = Component.literal(s).withStyle(st -> st.withFont(GuiStyle.font(TEXT_SCALE)));
        return (int) Math.ceil(font.width(c) * TEXT_SCALE);
    }

    /** Formats a duration in seconds as {@code m:ss}, or {@code HhMM} (hours, minutes) from one hour up. */
    private static String formatTime(long s) {
        if (s >= 3600) return String.format("%dh%02d", s / 3600, (s / 60) % 60);
        return String.format("%d:%02d", s / 60, s % 60);
    }

    /**
     * Converts a slider position in [0, 1] to a linear gain using a logarithmic curve
     * ({@code 10^(slider - 1)}, i.e. -20 dB per slider unit); 0 maps to silence, 1 to full gain.
     */
    private static float sliderToGain(double slider) {
        if (slider <= 0.0) return 0f;
        if (slider >= 1.0) return 1f;
        return (float) Math.pow(10.0, slider - 1.0);
    }

    /** Inverse of {@link #sliderToGain(double)} (for gains in (0, 1]). */
    private static double gainToSlider(float gain) {
        if (gain <= 0f) return 0.0;
        if (gain >= 1f) return 1.0;
        return 1.0 + Math.log10(gain);
    }

    /** Icon button that opens the current track's URL (after a confirmation screen); ignores non-http URLs. */
    private static final class LinkButton extends AbstractSpruceWidget {

        LinkButton(Position position, int size) {
            super(position);
            this.width = size;
            this.height = size;
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            String url = ExternalMusicManager.getInstance().getTrackUrl();
            if (url.isEmpty() || !url.startsWith("http")) return false;
            ConfirmLinkScreen.confirmLinkNow(Minecraft.getInstance().screen, url, false);
            return true;
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            GuiIcon.LINK.draw(g, this.getX(), this.getY(), this.getWidth(), this.getHeight());
            if (HoverTip.inside(mx, my, this.getX(), this.getY(), this.getWidth(), this.getHeight())) {
                HoverTip.show(g, this, "", Component.translatable("berlioz.tip.link"), mx, my);
            }
        }
    }

    /** Icon button that toggles the muted state of {@link ExternalMusicManager}. */
    private static final class MuteButton extends AbstractSpruceWidget {

        MuteButton(Position position, int size) {
            super(position);
            this.width = size;
            this.height = size;
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            ExternalMusicManager emm = ExternalMusicManager.getInstance();
            emm.setMuted(!emm.isMuted());
            return true;
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            GuiIcon icon = ExternalMusicManager.getInstance().isMuted() ? GuiIcon.VOLUME_OFF : GuiIcon.VOLUME_UP;
            icon.draw(g, this.getX(), this.getY(), this.getWidth(), this.getHeight());
        }
    }

    /** Pause at each end of the marquee scroll, in milliseconds. */
    private static final long MARQUEE_HOLD_MS = 2000L;
    /** Marquee scroll speed, in GUI pixels per second. */
    private static final float MARQUEE_SPEED = 20f;

    /**
     * Single-line text label drawn with the GUI font at a given scale.
     * Overlong text is either truncated with a tooltip (via {@link TextFit}) or, when {@link #marquee} is set,
     * scrolled back and forth.
     */
    private static final class ScaledLabel extends AbstractSpruceWidget {
        private final float scale;
        private final SpruceTextAlignment alignment;
        private Component text;
        /** Whether overlong text scrolls instead of being truncated. */
        boolean marquee = false;
        /** Time ({@link Util#getMillis()}) at which the current marquee cycle started; reset when the text changes. */
        private long marqueeStart = Util.getMillis();

        ScaledLabel(Position position, int w, int h, float scale,
                    SpruceTextAlignment alignment, Component text) {
            super(position);
            this.width = w;
            this.height = h;
            this.scale = scale;
            this.alignment = alignment;
            this.setText(text);
        }

        /** Sets the text (restyled with the scaled GUI font); restarts the marquee if the string changed. */
        void setText(Component text) {
            if (this.text == null || !this.text.getString().equals(text.getString())) {
                this.marqueeStart = Util.getMillis();
            }
            this.text = text.copy().withStyle(style -> style.withFont(GuiStyle.font(this.scale)));
        }

        void setWidth(int w) {
            this.width = w;
        }

        /**
         * Returns the current horizontal scroll offset in GUI pixels: hold at 0, scroll until the end of the text
         * is visible, hold, then jump back to 0 and repeat.
         *
         * @param overflow text width minus label width, in GUI pixels
         */
        private float marqueeOffset(int overflow) {
            long scrollMs = (long) (overflow * 1000f / MARQUEE_SPEED);
            long t = (Util.getMillis() - this.marqueeStart) % (MARQUEE_HOLD_MS * 2 + scrollMs);
            if (t < MARQUEE_HOLD_MS) return 0f;
            if (t < MARQUEE_HOLD_MS + scrollMs) return (t - MARQUEE_HOLD_MS) * MARQUEE_SPEED / 1000f;
            return overflow;
        }

        /**
         * Draws the text with shadow. In marquee mode, overlong text scrolls inside a scissored area with a
         * full-text tooltip on hover; otherwise it is aligned (left, center or right) and fitted to the width
         * through {@link TextFit}.
         */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            int fullW = (int) Math.ceil(font.width(this.text) * this.scale);
            if (this.marquee && fullW > this.getWidth()) {
                int x = this.getX();
                int y = this.getY();
                float offset = marqueeOffset(fullW - this.getWidth());
                g.enableScissor(x, y - 1, x + this.getWidth(), y + this.getHeight() + 1);
                g.pose().pushMatrix();
                g.pose().translate(x - offset, y);
                g.pose().scale(this.scale, this.scale);
                g.text(font, this.text, 0, 0, 0xffffffff, true);
                g.pose().popMatrix();
                g.disableScissor();
                if (HoverTip.inside(mx, my, x, y, this.getWidth(), this.getHeight())) {
                    HoverTip.show(g, this, "", Component.literal(this.text.getString()), mx, my);
                }
                return;
            }
            Style style = Style.EMPTY.withFont(GuiStyle.font(this.scale));
            int maxW = (int) (this.getWidth() / this.scale);
            int textW = Math.min(font.width(this.text), maxW);
            int xOffset = switch (this.alignment) {
                case CENTER -> (int) ((this.getWidth() - textW * this.scale) / 2.0f);
                case RIGHT -> (int) (this.getWidth() - textW * this.scale);
                default -> 0;
            };
            // On the HUD the mouse is (-1, -1), no tooltip outside menus
            TextFit.draw(g, font, this.text.getString(), style, this.getX() + xOffset, this.getY(),
                    this.getWidth() - xOffset, this.scale, 0xffffffff, true, mx, my);
        }
    }

    /** Read-only horizontal progress bar with a handle marker; the value is a fraction in [0, 1]. */
    private static final class ProgressBar extends AbstractSpruceWidget {
        private double value = 0.0;

        ProgressBar(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        void setValue(double v) { this.value = Mth.clamp(v, 0.0, 1.0); }

        void setWidth(int w) { this.width = Math.max(0, w); }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX(), y = this.getY(), w = this.getWidth(), h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.PANEL_BORDER);
            int filled = (int) (w * this.value);
            g.fill(x, y, x + filled, y + h, GuiStyle.PROGRESS);
            if (filled < w) {
                g.fill(x + filled - 1, y - 2, x + filled + 2, y + h + 2, 0xffffffff);
            }
        }
    }

    /**
     * Draggable volume slider, horizontal (fills left to right) or vertical (fills bottom to top).
     * Supports click, drag and mouse wheel (5% per notch).
     */
    private static final class VolumeSlider extends AbstractSpruceWidget {
        /** Slider position in [0, 1] (not the linear gain, see {@link #sliderToGain(double)}). */
        private double value = 1.0;
        private final boolean horizontal;
        /** Called with the new clamped value on every {@link #setValue(double)}; may be null. */
        DoubleConsumer listener;

        VolumeSlider(Position position, int w, int h, boolean horizontal) {
            super(position);
            this.width = w;
            this.height = h;
            this.horizontal = horizontal;
        }

        /** Clamps and stores the value, then notifies the listener (also when the value is unchanged). */
        void setValue(double v) {
            this.value = Mth.clamp(v, 0.0, 1.0);
            if (this.listener != null) this.listener.accept(this.value);
        }

        @Override
        protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
            this.updateFromMouse(event);
            return true;
        }

        @Override
        protected boolean onMouseDrag(MouseButtonEvent event, double dx, double dy) {
            this.updateFromMouse(event);
            return true;
        }

        @Override
        protected boolean onMouseScroll(double mx, double my, double sx, double sy) {
            this.setValue(this.value + sy * 0.05);
            return true;
        }

        private void updateFromMouse(MouseButtonEvent event) {
            if (this.horizontal) {
                this.setValue((event.x() - this.getX()) / this.getWidth());
            } else {
                this.setValue(1.0 - (event.y() - this.getY()) / this.getHeight());
            }
        }

        /** Draws the rail, the accent-colored filled part and a white handle marker, in the slider's orientation. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX(), y = this.getY(), w = this.getWidth(), h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.LIST_BORDER);               // rail
            if (this.horizontal) {
                int filled = (int) (w * this.value);
                g.fill(x, y, x + filled, y + h, GuiStyle.ACCENT);           // fill left -> right
                int handleX = x + filled;                                    // vertical handle
                g.fill(handleX - 1, y - 2, handleX + 1, y + h + 2, 0xffffffff);
            } else {
                int filled = (int) (h * this.value);
                g.fill(x, y + h - filled, x + w, y + h, GuiStyle.ACCENT);   // fill bottom -> top
                int handleY = y + h - filled;                                // horizontal handle
                g.fill(x - 2, handleY - 1, x + w + 2, handleY + 1, 0xffffffff);
            }
        }
    }
}
