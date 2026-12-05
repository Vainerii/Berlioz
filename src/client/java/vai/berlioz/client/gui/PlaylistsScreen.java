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

public class PlaylistsScreen extends SpruceScreen {
    private static final int CENTER_W = 300;
    private static final int TITLE_H = 20;
    private static final int GAP = 8;
    private static final int PADDING = GuiStyle.PADDING;
    private static final int BTN_H = 16;
    private static final int ROW_GAP = 4;

    private final Screen parent;
    private List<SavedPlaylists.Info> saved = List.of();
    private String selectedName = null;
    private Playlist selected = null;

    public PlaylistsScreen(Screen parent) {
        super(Component.translatable("berlioz.menu.playlists"));
        this.parent = parent;
    }

    @Override
    protected void init() {
        super.init();
        this.saved = SavedPlaylists.list();
        int side = GuiStyle.PANEL_WIDTH;
        int innerSide = side - PADDING * 2;

        SpruceContainerWidget root = new SpruceContainerWidget(Position.of(0, 0), this.width, this.height);
        root.addChild(new Label(Position.of(root, 0, 6), this.width, true,
                () -> Component.translatable("berlioz.menu.playlists"), GuiStyle.TEXT));

        root.addChild(new Panel(Position.of(root, 0, 0), side, this.height));
        root.addChild(new WideButton(Position.of(root, PADDING, PADDING), BerliozMenu.BUTTON_SIZE, BerliozMenu.BUTTON_SIZE,
                Component.empty(), BerliozMenu.ICON, () -> BerliozMenu.open(this, this.parent, BerliozMenu.Page.PLAYLISTS,
                        PADDING, PADDING + BerliozMenu.BUTTON_SIZE, Runnable::run)));
        int listTop = PADDING + BerliozMenu.BUTTON_SIZE + ROW_GAP;
        int actionsY = this.height - PADDING - BTN_H * 2 - ROW_GAP;
        SimpleListView list = new SimpleListView(Position.of(root, PADDING, listTop), innerSide,
                actionsY - ROW_GAP - listTop, this::rows);
        list.onClick = index -> {
            if (index < this.saved.size()) select(this.saved.get(index).name());
        };
        root.addChild(list);
        boolean has = this.selected != null;
        int bw = (innerSide - ROW_GAP) / 2;
        root.addChild(new WideButton(Position.of(root, PADDING, actionsY), bw, BTN_H,
                Component.translatable("berlioz.playlists.new"), this::askNew));
        root.addChild(new WideButton(Position.of(root, PADDING + bw + ROW_GAP, actionsY), bw, BTN_H,
                Component.translatable("berlioz.playlists.rename"), this::askRename).enabled(has));
        root.addChild(new WideButton(Position.of(root, PADDING, actionsY + BTN_H + ROW_GAP), bw, BTN_H,
                Component.translatable("berlioz.playlists.duplicate"), this::askDuplicate).enabled(has));
        root.addChild(new WideButton(Position.of(root, PADDING + bw + ROW_GAP, actionsY + BTN_H + ROW_GAP), bw, BTN_H,
                Component.translatable("berlioz.ambient.delete"), this::askDelete).enabled(has));

        int cx = Math.max(side + GAP, (this.width - CENTER_W) / 2);
        int top = TITLE_H + GAP;
        int panelH = this.height - top - GAP;
        int inner = CENTER_W - PADDING * 2;
        root.addChild(new Panel(Position.of(root, cx, top), CENTER_W, panelH));
        int labelH = (int) Math.ceil(this.font.lineHeight * GuiStyle.TEXT_SCALE);
        if (!has) {
            root.addChild(new Label(Position.of(root, cx, top + panelH / 2 - labelH / 2), CENTER_W, true,
                    () -> Component.translatable("berlioz.playlists.pick"), GuiStyle.TEXT_DIM));
            this.addRenderableWidget(root);
            return;
        }
        int y = top + PADDING;
        root.addChild(new Label(Position.of(root, cx + PADDING, y), inner, false,
                () -> Component.literal(this.selectedName), GuiStyle.TEXT_ACCENT));
        y += labelH + ROW_GAP;
        int addY = top + panelH - PADDING - GuiStyle.ADD_BUTTON_H;
        int urlY = addY - 2 - GuiStyle.URL_FIELD_H;
        TrackListWidget tracks = new TrackListWidget(Position.of(root, cx + PADDING, y), inner, urlY - ROW_GAP - y, false);
        tracks.setPlaylist(this.selected);
        root.addChild(tracks);
        SpruceTextFieldWidget url = new SpruceTextFieldWidget(Position.of(root, cx + PADDING, urlY), inner,
                GuiStyle.URL_FIELD_H, Component.literal("URL"));
        url.setRenderTextProvider((str, ignored) ->
                Component.literal(str).withStyle(s -> s.withFont(GuiStyle.FONT)).getVisualOrderText());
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

    private List<SimpleListView.Row> rows() {
        List<SimpleListView.Row> out = new ArrayList<>();
        if (this.saved.isEmpty()) {
            out.add(new SimpleListView.Row(Component.translatable("berlioz.playlists.none").getString(), "", false));
            return out;
        }
        for (SavedPlaylists.Info info : this.saved) {
            boolean isSelected = info.name().equals(this.selectedName);
            int count = isSelected && this.selected != null ? this.selected.size() : info.trackCount();
            out.add(new SimpleListView.Row(info.name(),
                    Component.translatable("berlioz.ambient.tracks", count).getString(), isSelected));
        }
        return out;
    }

    private void select(String name) {
        this.selectedName = name;
        Playlist playlist = SavedPlaylists.load(name);
        playlist.setOnChanged(() -> Minecraft.getInstance().execute(() -> SavedPlaylists.save(name, playlist)));
        this.selected = playlist;
        this.rebuildWidgets();
    }


    private static boolean isFreeName(String name, String allowed) {
        return !name.isEmpty() && (name.equals(allowed) || !SavedPlaylists.exists(name));
    }

    private void askNew() {
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.new"),
                "",
                Component.translatable("berlioz.playlists.create"), name -> PlaylistsScreen.isFreeName(name, null), name -> {
                    SavedPlaylists.save(name, new Playlist());
                    this.minecraft.setScreen(this);
                    select(name);
                }));
    }

    private void askRename() {
        String current = this.selectedName;
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.rename"),
                current, Component.translatable("berlioz.playlists.rename"), name -> PlaylistsScreen.isFreeName(name, current), name -> {
                    if (!name.equals(current)) SavedPlaylists.rename(current, name);
                    this.minecraft.setScreen(this);
                    select(name);
                }));
    }

    private void askDuplicate() {
        String current = this.selectedName;
        this.minecraft.setScreen(new NameInputScreen(this, Component.translatable("berlioz.playlists.duplicate"),
                "", Component.translatable("berlioz.playlists.duplicate"), name -> PlaylistsScreen.isFreeName(name, null), name -> {
                    SavedPlaylists.duplicate(current, name);
                    this.minecraft.setScreen(this);
                    select(name);
                }));
    }

    private void askDelete() {
        String current = this.selectedName;
        this.minecraft.setScreen(new ChoiceScreen(this, Component.translatable("berlioz.playlists.delete.title"),
                Component.translatable("berlioz.playlists.delete.message", current), List.of(
                        new ChoiceScreen.Choice(Component.translatable("berlioz.ambient.delete"), () -> {
                            SavedPlaylists.delete(current);
                            this.selectedName = null;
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

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            Font font = Minecraft.getInstance().font;
            Style style = Style.EMPTY.withFont(GuiStyle.FONT);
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
