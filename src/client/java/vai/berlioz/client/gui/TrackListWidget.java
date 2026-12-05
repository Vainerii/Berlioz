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
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.network.chat.Style;
import net.minecraft.resources.Identifier;

import java.util.function.IntConsumer;
import vai.berlioz.client.music.loader.Playlist;

/**
 * Scrollable list of Playlist tracks
 */
final class TrackListWidget extends AbstractSpruceWidget {
    private static final int INSET = 3;
    private static final int ENTRY_H = 24;
    private static final int ENTRY_GAP = 2;
    private static final int BTN = 7;
    private static final int BTN_VGAP = 1;
    private static final int SCROLL_STEP = 12;
    private static final float TEXT_SCALE = GuiStyle.TEXT_SCALE;
    private static final FontDescription FONT_DESC = GuiStyle.FONT;

    private static final Identifier ICON_MOVE_UP =
            Identifier.fromNamespaceAndPath("berlioz", "icon/move_up");
    private static final Identifier ICON_MOVE_DOWN =
            Identifier.fromNamespaceAndPath("berlioz", "icon/move_down");
    private static final Identifier ICON_REMOVE =
            Identifier.fromNamespaceAndPath("berlioz", "icon/remove");
    private static final Identifier ICON_PLAY =
            Identifier.fromNamespaceAndPath("berlioz", "icon/play");

    private final boolean withPlay;
    private Playlist playlist;
    private int currentIndex = -1;
    private boolean revealCurrent = false;
    private final ScrollBar bar = new ScrollBar();

    private static TrackListWidget activeRename = null;
    private int renamingIndex = -1;
    private final StringBuilder renameBuffer = new StringBuilder();

    IntConsumer onPlay = _ -> { };

    TrackListWidget(Position position, int w, int h, boolean withPlay) {
        super(position);
        this.width = w;
        this.height = h;
        this.withPlay = withPlay;
    }

    void setPlaylist(Playlist playlist) {
        this.playlist = playlist;
        this.bar.reset();
    }

    void setCurrentIndex(int index) {
        if (index != this.currentIndex) this.revealCurrent = this.withPlay && index >= 0;
        this.currentIndex = index;
    }

    private int rowStride() {
        return ENTRY_H + ENTRY_GAP;
    }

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
        if (index >= this.playlist.size() || within >= ENTRY_H) return false;
        int leftX = this.getX() + INSET;
        int removeX = leftX + entryWidth() - BTN;

        if (mx >= leftX && mx < leftX + BTN) {
            int b = within / (BTN + BTN_VGAP);
            if (within - b * (BTN + BTN_VGAP) >= BTN) return false;
            return clickLeftColumn(b, index);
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

    static boolean cancelActiveRename() {
        TrackListWidget w = activeRename;
        if (w == null || w.renamingIndex < 0) return false;
        w.endRename();
        return true;
    }

    private void beginRename(int index) {
        Playlist.Music music = this.playlist.get(index);
        if (music == null) return;
        this.renamingIndex = index;
        this.renameBuffer.setLength(0);
        this.renameBuffer.append(music.name());
        activeRename = this;
        this.setFocused(true);
    }

    private void commitRename() {
        int index = this.renamingIndex;
        Playlist.Music music = this.playlist != null ? this.playlist.get(index) : null;
        if (music != null) {
            String typed = this.renameBuffer.toString().strip();
            this.playlist.setAlias(index, typed);
        }
        endRename();
    }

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
            this.bar.reveal(this.currentIndex * rowStride(), this.currentIndex * rowStride() + ENTRY_H);
        }
        this.bar.render(g);
        if (n == 0) return;
        Font font = Minecraft.getInstance().font;
        g.enableScissor(x + 1, y + 1, x + w - 1, y + h - 1);
        for (int i = 0; i < n; i++) {
            int entryY = y + INSET - this.bar.scroll() + i * rowStride();
            if (entryY + ENTRY_H <= y || entryY >= y + h) continue;
            boolean inList = mx >= x && mx < x + w && my >= y && my < y + h;
            drawEntry(g, font, i, x + INSET, entryY, entryWidth(), inList ? mx : -1, inList ? my : -1);
        }
        g.disableScissor();
    }

    private void drawEntry(SpruceGuiGraphics g, Font font, int index, int ex, int ey, int ew, int mx, int my) {
        Playlist.Music music = this.playlist.get(index);
        if (music == null) return;
        boolean current = this.withPlay && index == this.currentIndex;
        int bg = current ? GuiStyle.ENTRY_CURRENT : GuiStyle.ENTRY_BG;
        g.fill(ex, ey, ex + ew, ey + ENTRY_H, bg);

        drawIconButton(g, ICON_MOVE_UP, ex, ey, mx, my);
        if (this.withPlay) {
            drawIconButton(g, ICON_PLAY, ex, ey + (BTN + BTN_VGAP), mx, my);
            drawIconButton(g, ICON_MOVE_DOWN, ex, ey + (BTN + BTN_VGAP) * 2, mx, my);
        } else {
            drawIconButton(g, ICON_MOVE_DOWN, ex, ey + (BTN + BTN_VGAP), mx, my);
        }

        int textX = ex + BTN + 3;
        int nameW = ex + ew - BTN - 2 - textX;
        if (index == this.renamingIndex) {
            drawRenameField(g, font, textX, ey + 2, nameW);
        } else {
            TextFit.draw(g, font, music.name(), Style.EMPTY.withFont(FONT_DESC), textX, ey + 3, nameW,
                    TEXT_SCALE, current ? GuiStyle.TEXT_ACCENT : GuiStyle.TEXT, false, mx, my);
        }

        Component dur = Component.literal(GuiStyle.formatDuration(music.duration()))
                .withStyle(s -> s.withFont(FONT_DESC));
        g.pose().pushMatrix();
        g.pose().translate(textX, ey + 13);
        g.pose().scale(TEXT_SCALE, TEXT_SCALE);
        g.text(font, dur, 0, 0, GuiStyle.TEXT_DIM, false);
        g.pose().popMatrix();

        int removeX = ex + ew - BTN;
        g.fill(removeX - 1, ey, ex + ew, ey + BTN + 1, bg);
        drawIconButton(g, ICON_REMOVE, removeX, ey, mx, my);
    }

    private void drawRenameField(SpruceGuiGraphics g, Font font, int x, int y, int w) {
        int h = (int) Math.ceil(font.lineHeight * TEXT_SCALE) + 2;
        g.fill(x - 1, y - 1, x + w, y + h, GuiStyle.LIST_BG);
        drawBorder(g, x - 1, y - 1, w + 1, h + 1, GuiStyle.ACCENT);
        boolean cursorOn = (System.currentTimeMillis() / 500) % 2 == 0;
        String text = this.renameBuffer + (cursorOn ? "_" : " ");
        Style style = Style.EMPTY.withFont(FONT_DESC);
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

    private static void drawIconButton(SpruceGuiGraphics g, Identifier icon, int bx, int by, int mx, int my) {
        boolean hovered = mx >= bx && mx < bx + BTN && my >= by && my < by + BTN;
        g.fill(bx, by, bx + BTN, by + BTN, hovered ? GuiStyle.BTN_HOVER : GuiStyle.BTN_BG);
        g.blitSprite(RenderPipelines.GUI_TEXTURED, icon, bx, by, BTN, BTN);
    }

    private static void drawBorder(SpruceGuiGraphics g, int x, int y, int w, int h, int color) {
        g.fill(x, y, x + w, y + 1, color);
        g.fill(x, y + h - 1, x + w, y + h, color);
        g.fill(x, y, x + 1, y + h, color);
        g.fill(x + w - 1, y, x + w, y + h, color);
    }
}
