package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.background.SimpleColorBackground;
import dev.lambdaurora.spruceui.border.SimpleBorder;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.MouseButtonEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;
import vai.berlioz.client.ModMenuIntegration;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * Burger menu on every Berlioz page
 */
final class BerliozMenu {
    static final Identifier ICON = Identifier.fromNamespaceAndPath("berlioz", "icon/menu");
    static final int BUTTON_SIZE = 16;

    enum Page { DJ, AMBIENT, PLAYLISTS }

    interface Opener {
        void open(int x, int y);
    }

    private BerliozMenu() {}

    static void open(Screen host, Screen root, Page current, int x, int y, Consumer<Runnable> guard) {
        Minecraft mc = Minecraft.getInstance();
        List<ChoiceScreen.Choice> items = new ArrayList<>();
        if (current != Page.DJ) {
            items.add(new ChoiceScreen.Choice(Component.translatable("berlioz.menu.dj"),
                    BerliozClientNetwork.hasPlaylistPermission(),
                    () -> guard.accept(() -> mc.setScreen(new MusicPlaylistScreen(root)))));
        }
        if (current != Page.AMBIENT) {
            items.add(new ChoiceScreen.Choice(Component.translatable("berlioz.menu.ambient"),
                    BerliozClientNetwork.hasAmbientPermission(),
                    () -> guard.accept(() -> mc.setScreen(new AmbientZoneScreen(root)))));
        }
        if (current != Page.PLAYLISTS) {
            items.add(new ChoiceScreen.Choice(Component.translatable("berlioz.menu.playlists"),
                    () -> guard.accept(() -> mc.setScreen(new PlaylistsScreen(root)))));
        }
        items.add(new ChoiceScreen.Choice(Component.translatable("berlioz.menu.config"),
                () -> mc.setScreen(ModMenuIntegration.createConfigScreen(host))));
        mc.setScreen(new MenuScreen(host, x, y, items));
    }

    private static final class MenuScreen extends SpruceScreen {
        private static final int WIDTH = 130;
        private static final int ITEM_H = 16;
        private static final int GAP = 2;
        private static final int PADDING = 3;

        private final Screen host;
        private final int x;
        private final int y;
        private final List<ChoiceScreen.Choice> items;

        MenuScreen(Screen host, int x, int y, List<ChoiceScreen.Choice> items) {
            super(Component.translatable("berlioz.menu.title"));
            this.host = host;
            this.x = x;
            this.y = y;
            this.items = items;
        }

        @Override
        protected void init() {
            super.init();
            if (this.host.width != this.width || this.host.height != this.height) {
                this.host.init(this.width, this.height);
            }
            int h = PADDING * 2 + this.items.size() * (ITEM_H + GAP) - GAP;
            int px = Math.max(0, Math.min(this.x, this.width - WIDTH));
            int py = Math.max(0, Math.min(this.y, this.height - h));
            SpruceContainerWidget panel = new SpruceContainerWidget(Position.of(px, py), WIDTH, h);
            panel.setBackground(new SimpleColorBackground(GuiStyle.PANEL_BG));
            panel.setBorder(new SimpleBorder(1, GuiStyle.ACCENT));
            int iy = PADDING;
            for (ChoiceScreen.Choice item : this.items) {
                panel.addChild(new WideButton(Position.of(panel, PADDING, iy), WIDTH - PADDING * 2, ITEM_H,
                        item.label, () -> {
                            item.action.run();
                            if (this.minecraft.screen == this) this.minecraft.setScreen(this.host);
                        }).enabled(item.enabled));
                iy += ITEM_H + GAP;
            }
            this.addRenderableWidget(panel);
        }

        @Override
        public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        }

        @Override
        public void extractRenderState(SpruceGuiGraphics graphics, int mouseX, int mouseY, float delta) {
            this.host.extractRenderState(graphics.vanilla(), -1, -1, delta);
            super.extractRenderState(graphics, mouseX, mouseY, delta);
        }

        @Override
        public boolean mouseClicked(MouseButtonEvent event, boolean doubleClick) {
            if (super.mouseClicked(event, doubleClick)) return true;
            onClose();
            return true;
        }

        @Override
        public boolean isPauseScreen() {
            return false;
        }

        @Override
        public void onClose() {
            this.minecraft.setScreen(this.host);
        }
    }
}
