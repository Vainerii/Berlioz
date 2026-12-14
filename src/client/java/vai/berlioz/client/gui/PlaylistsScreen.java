package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import dev.lambdaurora.spruceui.widget.text.SpruceTextFieldWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import vai.berlioz.client.music.loader.Playlist;
import vai.berlioz.client.music.loader.SavedPlaylists;

/**
 * Playlist management screen. The left panel browses saved playlists and folders (create, rename, duplicate, move,
 * delete); the center panel edits the tracks of the selected playlist and saves it on every change.
 */
public class PlaylistsScreen extends SpruceScreen {
    /** Width of the center (track editor) panel, in GUI units. */
    private static final int CENTER_W = 300;
    /** Height reserved at the top of the screen for the title, in GUI units. */
    private static final int TITLE_H = 20;
    private static final int GAP = 8;
    private static final int PADDING = GuiStyle.PADDING;
    private static final int BTN_H = 16;
    private static final int ROW_GAP = 4;

    private final Screen parent;
    private final PlaylistBrowser browser = new PlaylistBrowser(_ -> true);
    /** Item selected in the browser list, or null; may be a folder. */
    private SavedPlaylists.Item selectedItem = null;
    /** Loaded playlist of {@link #selectedItem}; null when nothing or a folder is selected. */
    private Playlist selected = null;

    public PlaylistsScreen(Screen parent) {
        super(Component.translatable("berlioz.menu.playlists"));
        this.parent = parent;
    }

    /**
     * Builds the layout: the {@link MenuHeader}; a left panel with the browser path line, the folder list and a 2x3
     * grid of action buttons (new, new folder, rename, duplicate, move, delete; enabled according to the
     * selection); and, when a playlist is selected, a center panel with its title, {@link TrackListWidget}, URL
     * field and add row. Without a playlist selected the center panel shows a "pick one" hint.
     */
    @Override
    protected void init() {
        super.init();
        this.browser.refresh();
        int side = GuiStyle.PANEL_WIDTH;
        int innerSide = side - PADDING * 2;
        int labelH = (int) Math.ceil(this.font.lineHeight * GuiStyle.TEXT_SCALE);

        SpruceContainerWidget root = new SpruceContainerWidget(Position.of(0, 0), this.width, this.height);
        root.addChild(new MenuHeader(Position.of(root, 0, 0), Component.translatable("berlioz.menu.playlists"),
                (mx, my) -> BerliozMenu.open(this, this.parent, BerliozMenu.Page.PLAYLISTS, mx, my, Runnable::run)));

        int leftTop = MenuHeader.BELOW;
        root.addChild(new Panel(Position.of(root, 0, leftTop), side, this.height - leftTop));
        int pathY = leftTop + PADDING;
        root.addChild(new PlaylistBrowser.PathLine(Position.of(root, PADDING, pathY), innerSide, this.browser));
        int listTop = pathY + labelH + ROW_GAP;
        int actionsY = this.height - PADDING - BTN_H * 3 - ROW_GAP * 2;
        SimpleListView list = new SimpleListView(Position.of(root, PADDING, listTop), innerSide,
                actionsY - ROW_GAP - listTop, () -> this.browser.rows(this.selectedItem, this.selected));
        list.onClick = index -> {
            SavedPlaylists.Item item = this.browser.at(index);
            if (item != null && !item.equals(this.selectedItem)) select(item);
        };
        list.onDoubleClick = index -> {
            if (this.browser.isUpRow(index)) {
                this.browser.up();
                clearSelection();
                return;
            }
            SavedPlaylists.Item item = this.browser.at(index);
            if (item != null && item.isFolder()) {
                this.browser.enter(item);
                clearSelection();
            }
        };
        root.addChild(list);

        boolean has = this.selectedItem != null;
        boolean hasPlaylist = has && !this.selectedItem.isFolder();
        int bw = (innerSide - ROW_GAP) / 2;
        int rightX = PADDING + bw + ROW_GAP;
        int row2 = actionsY + BTN_H + ROW_GAP;
        int row3 = row2 + BTN_H + ROW_GAP;
        root.addChild(new WideButton(Position.of(root, PADDING, actionsY), bw, BTN_H,
                Component.translatable("berlioz.playlists.new"), this::askNew));
        root.addChild(new WideButton(Position.of(root, rightX, actionsY), bw, BTN_H,
                Component.translatable("berlioz.playlists.newFolder"), this::askNewFolder));
        root.addChild(new WideButton(Position.of(root, PADDING, row2), bw, BTN_H,
                Component.translatable("berlioz.playlists.rename"), this::askRename).enabled(has));
        root.addChild(new WideButton(Position.of(root, rightX, row2), bw, BTN_H,
                Component.translatable("berlioz.playlists.duplicate"), this::askDuplicate).enabled(hasPlaylist));
        root.addChild(new WideButton(Position.of(root, PADDING, row3), bw, BTN_H,
                Component.translatable("berlioz.playlists.move"), this::askMove).enabled(has));
        root.addChild(new WideButton(Position.of(root, rightX, row3), bw, BTN_H,
                Component.translatable("berlioz.ambient.delete"), this::askDelete).enabled(has));

        int cx = Math.max(side + GAP, (this.width - CENTER_W) / 2);
        int top = TITLE_H + GAP;
        int panelH = this.height - top - GAP;
        int inner = CENTER_W - PADDING * 2;
        root.addChild(new Panel(Position.of(root, cx, top), CENTER_W, panelH));
        if (!hasPlaylist) {
            root.addChild(new Label(Position.of(root, cx, top + panelH / 2 - labelH / 2), CENTER_W, true,
                    () -> Component.translatable("berlioz.playlists.pick"), GuiStyle.TEXT_DIM));
            this.addRenderableWidget(root);
            return;
        }
        int y = top + PADDING;
        String title = this.selectedItem.name();
        root.addChild(new Label(Position.of(root, cx + PADDING, y), inner, false,
                () -> Component.literal(title), GuiStyle.TEXT_ACCENT));
        y += labelH + ROW_GAP;
        int addY = top + panelH - PADDING - GuiStyle.ADD_BUTTON_H;
        int urlY = addY - 2 - GuiStyle.URL_FIELD_H;
        TrackListWidget tracks = new TrackListWidget(Position.of(root, cx + PADDING, y), inner, urlY - ROW_GAP - y, false);
        tracks.setPlaylist(this.selected);
        root.addChild(tracks);
        SpruceTextFieldWidget url = new FontTextField(Position.of(root, cx + PADDING, urlY), inner,
                GuiStyle.URL_FIELD_H, Component.literal("URL"));
        root.addChild(url);
        PlaylistEditor editor = new PlaylistEditor(this, () -> this.selected, PlaylistEditor.UNLIMITED,
                "berlioz.playlists.clear.message", () -> { }, _ -> { });
        EditorRow.add(root, cx + PADDING, addY, inner, GuiStyle.ADD_BUTTON_H, () -> {
            String text = url.getText().trim();
            url.setText("");
            editor.submit(text);
        }, editor::askClear, null, null);
        this.addRenderableWidget(root);
    }

    /**
     * Selects an item and rebuilds the widgets. For a playlist, loads it from disk and registers a change listener
     * that saves it back on the client thread.
     */
    private void select(SavedPlaylists.Item item) {
        this.selectedItem = item;
        this.selected = null;
        if (!item.isFolder()) {
            Playlist playlist = SavedPlaylists.load(item);
            playlist.setOnChanged(() -> Minecraft.getInstance().execute(() -> SavedPlaylists.save(item, playlist)));
            this.selected = playlist;
        }
        this.rebuildWidgets();
    }

    private void clearSelection() {
        this.selectedItem = null;
        this.selected = null;
        this.rebuildWidgets();
    }

    /** Refreshes the current folder listing and selects the entry equal to {@code item}, or clears the selection. */
    private void reselect(SavedPlaylists.Item item) {
        this.browser.refresh();
        for (SavedPlaylists.Item fresh : SavedPlaylists.children(this.browser.current())) {
            if (fresh.equals(item)) {
                select(fresh);
                return;
            }
        }
        clearSelection();
    }

    /** Returns whether {@code name} is non-empty and unused in the current folder, ignoring {@code except}. */
    private boolean isFreeName(String name, SavedPlaylists.Item except) {
        return !name.isEmpty() && !SavedPlaylists.nameTaken(this.browser.current(), name, except);
    }

    private void askNew() {
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.new"), "",
                Component.translatable("berlioz.playlists.create"), name -> isFreeName(name, null), name -> {
                    SavedPlaylists.Item item = SavedPlaylists.createPlaylist(this.browser.current(), name, new Playlist());
                    this.minecraft.setScreen(this);
                    reselect(item);
                }));
    }

    private void askNewFolder() {
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.newFolder"), "",
                Component.translatable("berlioz.playlists.create"), name -> isFreeName(name, null), name -> {
                    SavedPlaylists.Item item = SavedPlaylists.createFolder(this.browser.current(), name);
                    this.minecraft.setScreen(this);
                    reselect(item);
                }));
    }

    private void askRename() {
        SavedPlaylists.Item current = this.selectedItem;
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.rename"),
                current.name(), Component.translatable("berlioz.playlists.rename"), name -> isFreeName(name, current),
                name -> {
                    if (!name.equals(current.name())) SavedPlaylists.rename(current, name);
                    this.minecraft.setScreen(this);
                    reselect(current);
                }));
    }

    private void askDuplicate() {
        SavedPlaylists.Item current = this.selectedItem;
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.duplicate"), "",
                Component.translatable("berlioz.playlists.duplicate"), name -> isFreeName(name, null), name -> {
                    SavedPlaylists.Item copy = SavedPlaylists.duplicate(current, name);
                    this.minecraft.setScreen(this);
                    reselect(copy);
                }));
    }

    /**
     * Opens a folder picker to move the selected item. Moving into the current folder is a no-op; moving a folder
     * into itself or onto a taken name is refused with a dialog.
     */
    private void askMove() {
        SavedPlaylists.Item current = this.selectedItem;
        SavedPlaylists.Item from = this.browser.current();
        this.minecraft.setScreen(PlaylistPickerScreen.folders(this,
                Component.translatable("berlioz.playlists.move.title", current.name()), target -> {
                    if (target.equals(from)) {
                        this.minecraft.setScreen(this);
                        return;
                    }
                    if (current.isFolder() && SavedPlaylists.isInside(current, target)) {
                        refuseMove(Component.translatable("berlioz.playlists.move.intoItself", current.name()));
                        return;
                    }
                    if (SavedPlaylists.nameTaken(target, current.name(), null)) {
                        refuseMove(Component.translatable("berlioz.playlists.move.nameTaken", current.name()));
                        return;
                    }
                    SavedPlaylists.move(current, target);
                    this.minecraft.setScreen(this);
                    this.browser.refresh();
                    clearSelection();
                }));
    }

    private void refuseMove(Component message) {
        this.minecraft.setScreen(new ChoiceScreen(this, Component.translatable("berlioz.playlists.move.refused"),
                message, List.of(new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.ok"),
                        () -> this.minecraft.setScreen(this)))));
    }

    /**
     * Opens a confirmation dialog (folder or playlist wording) for deleting the selected item; confirming deletes
     * it, clears the selection and returns to this screen.
     */
    private void askDelete() {
        SavedPlaylists.Item current = this.selectedItem;
        Component title;
        Component message;
        if (current.isFolder()) {
            title = Component.translatable("berlioz.playlists.deleteFolder.title");
            message = Component.translatable("berlioz.playlists.deleteFolder.message", current.name());
        } else {
            title = Component.translatable("berlioz.playlists.delete.title");
            message = Component.translatable("berlioz.playlists.delete.message", current.name());
        }
        this.minecraft.setScreen(new ChoiceScreen(this, title, message, List.of(
                new ChoiceScreen.Choice(Component.translatable("berlioz.ambient.delete"), () -> {
                    SavedPlaylists.delete(current);
                    this.selectedItem = null;
                    this.selected = null;
                    this.minecraft.setScreen(this);
                }),
                new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"),
                        () -> this.minecraft.setScreen(this)))));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape() && TrackListWidget.cancelActiveRename()) return true;
        return super.keyPressed(event);
    }

    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {}

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }

    /** Bordered background rectangle. */
    private static final class Panel extends AbstractSpruceWidget {
        Panel(Position position, int w, int h) {
            super(position);
            this.width = w;
            this.height = h;
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            int x = this.getX();
            int y = this.getY();
            int w = this.getWidth();
            int h = this.getHeight();
            g.fill(x, y, x + w, y + h, GuiStyle.PANEL_BG);
            g.fill(x, y, x + w, y + 1, GuiStyle.PANEL_BORDER);
            g.fill(x, y + h - 1, x + w, y + h, GuiStyle.PANEL_BORDER);
            g.fill(x, y, x + 1, y + h, GuiStyle.PANEL_BORDER);
            g.fill(x + w - 1, y, x + w, y + h, GuiStyle.PANEL_BORDER);
        }
    }

    /** Non-interactive single-line text, optionally centered, truncated to its width by {@link TextFit}. */
    private static final class Label extends AbstractSpruceWidget {
        private final boolean centered;
        private final Supplier<Component> text;
        private final int color;

        Label(Position position, int w, boolean centered, Supplier<Component> text, int color) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.centered = centered;
            this.text = text;
            this.color = color;
            this.setActive(false);
        }

        /** Draws the label text, horizontally centered when requested, truncated to the remaining width. */
        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            Style style = Style.EMPTY.withFont(GuiStyle.font());
            String s = this.text.get().getString();
            int x = this.getX();
            if (this.centered) {
                int textW = (int) (font.width(Component.literal(s).withStyle(style)) * GuiStyle.TEXT_SCALE);
                x += Math.max(0, (this.getWidth() - textW) / 2);
            }
            TextFit.draw(g, font, s, style, x, this.getY(), this.getWidth() - (x - this.getX()),
                    GuiStyle.TEXT_SCALE, this.color, false, mx, my);
        }
    }
}
