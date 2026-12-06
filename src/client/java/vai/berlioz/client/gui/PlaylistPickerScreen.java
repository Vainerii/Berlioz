package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vai.berlioz.client.music.loader.SavedPlaylists;

// Browses the saved playlists: picks a playlist (load) or a destination folder (move)
final class PlaylistPickerScreen extends SpruceScreen {
    private static final int PANEL_W = 200;
    private static final int PADDING = GuiStyle.PADDING;
    private static final int BTN_H = 16;
    private static final int GAP = 4;
    private static final int LIST_H = 160;

    private final Screen parent;
    private final boolean folderMode;
    private final Consumer<SavedPlaylists.Item> onPick;
    private final PlaylistBrowser browser;
    private SavedPlaylists.Item selectedFolder = null;

    private PlaylistPickerScreen(Screen parent, Component title, boolean folderMode,
                                 Consumer<SavedPlaylists.Item> onPick) {
        super(title);
        this.parent = parent;
        this.folderMode = folderMode;
        this.onPick = onPick;
        this.browser = new PlaylistBrowser(item -> !folderMode || item.isFolder());
    }

    static PlaylistPickerScreen playlists(Screen parent, Component title, Consumer<SavedPlaylists.Item> onPick) {
        return new PlaylistPickerScreen(parent, title, false, onPick);
    }

    static PlaylistPickerScreen folders(Screen parent, Component title, Consumer<SavedPlaylists.Item> onPick) {
        return new PlaylistPickerScreen(parent, title, true, onPick);
    }

    @Override
    protected void init() {
        super.init();
        this.browser.refresh();
        int inner = PANEL_W - PADDING * 2;
        int labelH = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
        int listH = Math.min(LIST_H, this.height - 80);
        int listTop = PADDING + labelH + GAP;
        int panelH = listTop + listH + GAP + BTN_H + PADDING;
        SpruceContainerWidget panel = new SpruceContainerWidget(
                Position.of((this.width - PANEL_W) / 2, (this.height - panelH) / 2), PANEL_W, panelH);
        panel.setBackground(new SimpleColorBackground(GuiStyle.PANEL_BG));
        panel.setBorder(new SimpleBorder(1, GuiStyle.PANEL_BORDER));

        panel.addChild(new PlaylistBrowser.PathLine(Position.of(panel, PADDING, PADDING), inner, this.browser));
        SimpleListView list = new SimpleListView(Position.of(panel, PADDING, listTop), inner, listH,
                () -> this.browser.rows(this.selectedFolder, null));
        list.onClick = index -> {
            if (this.browser.isUpRow(index)) {
                this.browser.up();
                this.selectedFolder = null;
                return;
            }
            SavedPlaylists.Item item = this.browser.at(index);
            if (item == null) return;
            if (item.isFolder()) {
                this.selectedFolder = item;
            } else {
                this.onPick.accept(item);
            }
        };
        list.onDoubleClick = index -> {
            SavedPlaylists.Item item = this.browser.at(index);
            if (item != null && item.isFolder()) {
                this.browser.enter(item);
                this.selectedFolder = null;
            }
        };
        panel.addChild(list);

        int btnY = listTop + listH + GAP;
        if (this.folderMode) {
            int bw = (inner - GAP) / 2;
            panel.addChild(new WideButton(Position.of(panel, PADDING, btnY), bw, BTN_H,
                    Component.translatable("berlioz.playlists.moveHere"), () -> this.onPick.accept(
                            this.selectedFolder != null ? this.selectedFolder : this.browser.current())));
            panel.addChild(new WideButton(Position.of(panel, PADDING + bw + GAP, btnY), bw, BTN_H,
                    Component.translatable("berlioz.dialog.cancel"), this::onClose));
        } else {
            panel.addChild(new WideButton(Position.of(panel, PADDING, btnY), inner, BTN_H,
                    Component.translatable("berlioz.dialog.cancel"), this::onClose));
        }
        this.addRenderableWidget(panel);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    @Override
    public void onClose() {
        this.minecraft.setScreen(this.parent);
    }
}
