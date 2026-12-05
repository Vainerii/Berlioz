package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vai.berlioz.client.music.loader.SavedPlaylists;

final class PlaylistPickerScreen extends SpruceScreen {
    private static final int PANEL_W = 200;
    private static final int PADDING = GuiStyle.PADDING;
    private static final int BTN_H = 16;
    private static final int GAP = 4;
    private static final int LIST_H = 160;

    private final Screen parent;
    private final Consumer<String> onPick;
    private List<SavedPlaylists.Info> saved = List.of();

    PlaylistPickerScreen(Screen parent, Component title, Consumer<String> onPick) {
        super(title);
        this.parent = parent;
        this.onPick = onPick;
    }

    @Override
    protected void init() {
        super.init();
        this.saved = SavedPlaylists.list();
        int inner = PANEL_W - PADDING * 2;
        int listH = Math.min(LIST_H, this.height - 80);
        int panelH = PADDING + listH + GAP + BTN_H + PADDING;
        SpruceContainerWidget panel = new SpruceContainerWidget(
                Position.of((this.width - PANEL_W) / 2, (this.height - panelH) / 2), PANEL_W, panelH);
        panel.setBackground(new SimpleColorBackground(GuiStyle.PANEL_BG));
        panel.setBorder(new SimpleBorder(1, GuiStyle.PANEL_BORDER));

        SimpleListView list = new SimpleListView(Position.of(panel, PADDING, PADDING), inner, listH, this::rows);
        list.onClick = index -> {
            if (index < this.saved.size()) this.onPick.accept(this.saved.get(index).name());
        };
        panel.addChild(list);
        panel.addChild(new WideButton(Position.of(panel, PADDING, PADDING + listH + GAP), inner, BTN_H,
                Component.translatable("berlioz.dialog.cancel"), this::onClose));
        this.addRenderableWidget(panel);
    }

    private List<SimpleListView.Row> rows() {
        List<SimpleListView.Row> out = new ArrayList<>();
        if (this.saved.isEmpty()) {
            out.add(new SimpleListView.Row(Component.translatable("berlioz.playlists.none").getString(), "", false));
            return out;
        }
        for (SavedPlaylists.Info info : this.saved) {
            out.add(new SimpleListView.Row(info.name(),
                    Component.translatable("berlioz.ambient.tracks", info.trackCount()).getString(), false));
        }
        return out;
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
