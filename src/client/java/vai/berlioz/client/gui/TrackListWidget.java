package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import com.mojang.blaze3d.platform.InputConstants;
import net.minecraft.client.input.CharacterEvent;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;

import java.util.function.IntConsumer;
import vai.berlioz.client.music.loader.Playlist;

/**
 * Scrollable list of {@link Playlist} tracks. Each row has move up/down buttons, an optional play button, the track
 * name (double-click to rename), its duration and a remove button. Edits are applied directly to the playlist.
 * All sizes are in GUI units (pixels).
 */
final class TrackListWidget extends AbstractSpruceWidget {
    /** Padding between the list border and the entries. */
    private static final int INSET = 3;
    /** Row height without the play button. */
    private static final int ENTRY_H = 24;
    /** Row height with the play button. */
    private static final int ENTRY_H_WITH_PLAY = 30;
    private static final int ENTRY_GAP = 2;
    /** Width and height of the small icon buttons. */
    private static final int BTN = 9;
    private static final int BTN_VGAP = 1;
    /** Height of the play button; must be even. */
    private static final int PLAY_H = 10;
    /** Pixels scrolled per wheel notch. */
    private static final int SCROLL_STEP = 12;
    private static final float TEXT_SCALE = GuiStyle.TEXT_SCALE;

    /** Whether rows show a play button and the current track is highlighted. */
    private final boolean withPlay;
    private final int entryH;
    private Playlist playlist;
    /** Index of the playing track, or -1 for none. */
    private int currentIndex = -1;
    /** Set when the current track changed and must be scrolled into view on the next render. */
    private boolean revealCurrent = false;
    private final ScrollBar bar = new ScrollBar();

    /** The widget currently renaming a track, shared so {@link #cancelActiveRename()} can reach it; null if none. */
    private static TrackListWidget activeRename = null;
    /** Index of the track being renamed, or -1 when not renaming. */
    private int renamingIndex = -1;
    /** Text typed so far for the rename in progress. */
    private final StringBuilder renameBuffer = new StringBuilder();

    /** Called with the row index when a play button is clicked. */
    IntConsumer onPlay = _ -> { };

    /**
     * @param w widget width in GUI units
     * @param h widget height in GUI units
     * @param withPlay true to show a play button per row and highlight the current track
     */
    TrackListWidget(Position position, int w, int h, boolean withPlay) {
        super(position);
        this.width = w;
        this.height = h;
        this.withPlay = withPlay;
        this.entryH = withPlay ? ENTRY_H_WITH_PLAY : ENTRY_H;
    }

    /** Sets the displayed playlist and resets the scroll position. */
    void setPlaylist(Playlist playlist) {
        this.playlist = playlist;
        this.bar.reset();
    }

    /** Sets the playing track (-1 for none); a change requests scrolling to it on the next render (play mode only). */
    void setCurrentIndex(int index) {
        if (index != this.currentIndex) this.revealCurrent = this.withPlay && index >= 0;
        this.currentIndex = index;
    }

    private int rowStride() {
        return this.entryH + ENTRY_GAP;
    }

    /** Recomputes the scroll bar geometry from the current position, size and entry count. */
    private void layoutBar() {
        int n = (this.playlist != null) ? this.playlist.size() : 0;
        int contentH = Math.max(0, n * rowStride() - ENTRY_GAP);  // no trailing gap
        this.bar.layout(this.getX() + this.getWidth() - 1 - ScrollBar.WIDTH, this.getY() + 1,
                this.getHeight() - 2, this.getHeight() - INSET * 2, contentH);
    }

    private int entryWidth() {
        return this.getWidth() - INSET * 2 - ScrollBar.RESERVED;
    }

    @Override
    protected boolean onMouseScroll(double mx, double my, double sx, double sy) {
        layoutBar();
        this.bar.wheel(sy, SCROLL_STEP);
        return true;
    }

    @Override
    protected boolean onMouseDrag(MouseButtonEvent event, double dx, double dy) {
        layoutBar();
        return this.bar.drag(event.y());
    }

    @Override
    protected boolean onMouseRelease(MouseButtonEvent event) {
        return this.bar.release();
    }

    /**
     * Handles a click: scroll bar first, then the left button column (move/play), the remove button, and a
     * double-click on the name area which starts a rename. Any click commits a rename in progress.
     */
    @Override
    protected boolean onMouseClick(MouseButtonEvent event, boolean dbl) {
        if (this.playlist == null) return false;
        layoutBar();
        if (this.bar.click(event.x(), event.y())) return true;
        if (this.renamingIndex >= 0) commitRename();  // any click ends the rename in progress
        int mx = (int) event.x();
        int my = (int) event.y();
        int rel = my - (this.getY() + INSET) + this.bar.scroll();
        if (rel < 0) return false;
        int index = rel / rowStride();
        int within = rel % rowStride();
        if (index >= this.playlist.size() || within >= this.entryH) return false;
        int leftX = this.getX() + INSET;
        int removeX = leftX + entryWidth() - BTN;

        if (mx >= leftX && mx < leftX + BTN) {
            int[] tops = leftTops();
            for (int b = 0; b < tops.length; b++) {
                if (within >= tops[b] && within < tops[b] + leftHeight(b)) return clickLeftColumn(b, index);
            }
            return false;
        }
        if (mx >= removeX && mx < removeX + BTN && within < BTN) {
            this.playlist.removeMusic(index);
            return true;
        }
        if (dbl && mx >= leftX + BTN + 3 && mx < removeX) {
            beginRename(index);
            return true;
        }
        return false;
    }

    /**
     * Aborts the rename in progress, if any, discarding the typed text.
     *
     * @return true if a rename was cancelled
     */
    static boolean cancelActiveRename() {
        TrackListWidget w = activeRename;
        if (w == null || w.renamingIndex < 0) return false;
        w.endRename();
        return true;
    }

    /** Starts renaming the track, pre-filling the buffer with its current name, and takes focus. */
    private void beginRename(int index) {
        Playlist.Music music = this.playlist.get(index);
        if (music == null) return;
        this.renamingIndex = index;
        this.renameBuffer.setLength(0);
        this.renameBuffer.append(music.name());
        activeRename = this;
        this.setFocused(true);
    }

    /** Stores the stripped buffer text as the track alias via {@link Playlist#setAlias}, then ends the rename. */
    private void commitRename() {
        int index = this.renamingIndex;
        Playlist.Music music = this.playlist != null ? this.playlist.get(index) : null;
        if (music != null) {
            String typed = this.renameBuffer.toString().strip();
            this.playlist.setAlias(index, typed);
        }
        endRename();
    }

    /** Leaves rename mode without saving. */
    private void endRename() {
        this.renamingIndex = -1;
        this.renameBuffer.setLength(0);
        if (activeRename == this) activeRename = null;
    }

    @Override
    protected boolean onCharTyped(CharacterEvent event) {
        if (this.renamingIndex < 0 || !event.isAllowedChatCharacter()) return false;
        this.renameBuffer.append(event.codepointAsString());
        return true;
    }

    /** While renaming: Enter commits, Escape cancels, Backspace deletes one code point. Other keys pass through. */
    @Override
    protected boolean onKeyPress(KeyEvent event) {
        if (this.renamingIndex < 0) return false;
        switch (event.key()) {
            case InputConstants.KEY_RETURN, InputConstants.KEY_NUMPADENTER -> commitRename();
            case InputConstants.KEY_ESCAPE -> endRename();
            case InputConstants.KEY_BACKSPACE -> {
                int len = this.renameBuffer.length();
                if (len > 0) this.renameBuffer.setLength(this.renameBuffer.offsetByCodePoints(len, -1));
            }
            default -> { return false; }
        }
        return true;
    }

    /** Returns the top offset, within a row, of each button of the left column (up, [play], down). */
    private int[] leftTops() {
        if (!this.withPlay) return new int[] {0, BTN + BTN_VGAP};
        return new int[] {0, BTN + BTN_VGAP, BTN + BTN_VGAP + PLAY_H + BTN_VGAP};
    }

    private int leftHeight(int button) {
        return this.withPlay && button == 1 ? PLAY_H : BTN;
    }

    /**
     * Runs the action of a left-column button: move up, play (play mode only) or move down.
     *
     * @param button position in the column, matching {@link #leftTops()}
     * @return false if the button number is unknown
     */
    private boolean clickLeftColumn(int button, int index) {
        if (this.withPlay) {
            switch (button) {
                case 0 -> this.playlist.upMusic(index);
                case 1 -> this.onPlay.accept(index);
                case 2 -> this.playlist.downMusic(index);
                default -> { return false; }
            }
        } else {
            switch (button) {
                case 0 -> this.playlist.upMusic(index);
                case 1 -> this.playlist.downMusic(index);
                default -> { return false; }
            }
        }
        return true;
    }

    /**
     * Draws the list background, border and scroll bar, then the visible rows clipped to the list. Also commits a
     * pending rename when the widget loses focus or its row vanished, and scrolls the current track into view once
     * after it changes.
     */
    @Override
    protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        g.fill(x, y, x + w, y + h, GuiStyle.LIST_BG);
        drawBorder(g, x, y, w, h, GuiStyle.LIST_BORDER);

        layoutBar();
        int n = (this.playlist != null) ? this.playlist.size() : 0;
        if (this.renamingIndex >= 0 && (!this.isFocused() || this.renamingIndex >= n)) commitRename();
        if (this.revealCurrent && this.currentIndex < n) {
            this.revealCurrent = false;
            this.bar.reveal(this.currentIndex * rowStride(), this.currentIndex * rowStride() + this.entryH);
        }
        this.bar.render(g);
        if (n == 0) return;
        Font font = Minecraft.getInstance().font;
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        for (int i = 0; i < n; i++) {
            int entryY = y + INSET - this.bar.scroll() + i * rowStride();
            if (entryY + this.entryH <= y || entryY >= y + h) continue;
            boolean inList = mx >= x && mx < x + w && my >= y && my < y + h;
            drawEntry(g, font, i, x + INSET, entryY, entryWidth(), inList ? mx : -1, inList ? my : -1);
        }
        g.disableScissor();
    }

    /**
     * Draws one row.
     *
     * @param mx mouse x for hover effects, or -1 when the mouse is outside the list
     * @param my mouse y for hover effects, or -1 when the mouse is outside the list
     */
    private void drawEntry(SpruceGuiGraphics g, Font font, int index, int ex, int ey, int ew, int mx, int my) {
        Playlist.Music music = this.playlist.get(index);
        if (music == null) return;
        boolean current = this.withPlay && index == this.currentIndex;
        int bg = current ? GuiStyle.ENTRY_CURRENT : GuiStyle.ENTRY_BG;
        g.fill(ex, ey, ex + ew, ey + this.entryH, bg);

        int[] tops = leftTops();
        GuiIcon[] icons = this.withPlay
                ? new GuiIcon[] {GuiIcon.MOVE_UP, GuiIcon.PLAY, GuiIcon.MOVE_DOWN}
                : new GuiIcon[] {GuiIcon.MOVE_UP, GuiIcon.MOVE_DOWN};
        for (int b = 0; b < tops.length; b++) {
            drawIconButton(g, icons[b], ex, ey + tops[b], leftHeight(b), mx, my);
        }

        int textX = ex + BTN + 3;
        int nameW = ex + ew - BTN - 2 - textX;
        if (index == this.renamingIndex) {
            drawRenameField(g, font, textX, ey + 2, nameW);
        } else {
            TextFit.draw(g, font, music.name(), Style.EMPTY.withFont(GuiStyle.font()), textX, ey + 3, nameW,
                    TEXT_SCALE, current ? GuiStyle.TEXT_ACCENT : GuiStyle.TEXT, false, mx, my);
        }

        Component dur = Component.literal(GuiStyle.formatDuration(music.duration()))
                .withStyle(s -> s.withFont(GuiStyle.font()));
        g.pose().pushMatrix();
        g.pose().translate(textX, ey + this.entryH - 11);
        g.pose().scale(TEXT_SCALE, TEXT_SCALE);
        g.text(font, dur, 0, 0, GuiStyle.TEXT_DIM, false);
        g.pose().popMatrix();

        int removeX = ex + ew - BTN;
        g.fill(removeX - 1, ey, ex + ew, ey + BTN + 1, bg);
        drawIconButton(g, GuiIcon.REMOVE, removeX, ey, BTN, mx, my);
    }

    /** Draws the inline rename box with a blinking cursor (500 ms period), showing the tail of long text. */
    private void drawRenameField(SpruceGuiGraphics g, Font font, int x, int y, int w) {
        int h = (int) Math.ceil(font.lineHeight * TEXT_SCALE) + 2;
        g.fill(x - 1, y - 1, x + w, y + h, GuiStyle.LIST_BG);
        drawBorder(g, x - 1, y - 1, w + 1, h + 1, GuiStyle.ACCENT);
        boolean cursorOn = (System.currentTimeMillis() / 500) % 2 == 0;
        String text = this.renameBuffer + (cursorOn ? "_" : " ");
        Style style = Style.EMPTY.withFont(GuiStyle.font());
        int maxW = (int) ((w - 2) / TEXT_SCALE);
        String shown = font.plainSubstrByWidth(text, maxW, true);
        while (font.width(Component.literal(shown).withStyle(style)) > maxW && !shown.isEmpty()) {
            shown = shown.substring(1);
        }
        g.pose().pushMatrix();
        g.pose().translate(x + 1, y + 1);
        g.pose().scale(TEXT_SCALE, TEXT_SCALE);
        g.text(font, Component.literal(shown).withStyle(style), 0, 0, GuiStyle.TEXT, false);
        g.pose().popMatrix();
    }

    /** Draws a {@link #BTN}-wide icon button of height {@code h}, highlighted when the mouse is over it. */
    private static void drawIconButton(SpruceGuiGraphics g, GuiIcon icon, int bx, int by, int h, int mx, int my) {
        boolean hovered = HoverTip.inside(mx, my, bx, by, BTN, h);
        g.fill(bx, by, bx + BTN, by + h, hovered ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG);
        icon.draw(g, bx, by, BTN, h);
    }

    /** Draws a 1-pixel rectangle outline inside the given bounds. */
    private static void drawBorder(SpruceGuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
