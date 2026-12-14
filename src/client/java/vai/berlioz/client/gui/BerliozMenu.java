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
import vai.berlioz.client.ModMenuIntegration;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * Burger menu shown on every Berlioz page: a popup listing the other pages and the config screen.
 */
final class BerliozMenu {
    /** Side of the square burger button, in GUI units. */
    static final int BUTTON_SIZE = 16;

    /** Berlioz pages reachable from the menu. */
    enum Page { DJ, AMBIENT, PLAYLISTS }

    /** Callback invoked with the screen position of the burger button when it is clicked. */
    interface Opener {
        void open(int x, int y);
    }

    private BerliozMenu() {}

    /**
     * Opens the menu popup over {@code host}, listing every page except {@code current} plus the config entry.
     * The DJ and ambient entries are enabled only with the matching server permission.
     *
     * @param host   screen drawn behind the popup and restored when it closes
     * @param root   screen the opened pages return to when closed
     * @param x      preferred left of the popup, clamped to the window
     * @param y      preferred top of the popup, clamped to the window
     * @param guard  receives the page switch so the caller can intercept it (e.g. to confirm discarding changes)
     */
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

    /** Popup screen that renders {@code host} underneath and a panel of buttons on top. */
    private static final class MenuScreen extends SpruceScreen {
        /** Panel width, in GUI units. */
        private static final int WIDTH = 130;
        /** Height of one entry, in GUI units. */
        private static final int ITEM_H = 16;
        /** Vertical gap between entries, in GUI units. */
        private static final int GAP = 2;
        /** Inner padding of the panel, in GUI units. */
        private static final int PADDING = 3;

        private final Screen host;
        /** Preferred top-left of the panel; clamped to the window in {@link #init()}. */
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

        /**
         * Re-lays out the host if the window size differs, then builds the panel. Choosing an entry runs its action,
         * then returns to the host unless the action opened another screen.
         */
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

        /** Draws nothing; the host screen is drawn in {@link #extractRenderState}. */
        @Override
        public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        }

        /** Draws the host with no mouse position (no hover), then the panel. */
        @Override
        public void extractRenderState(SpruceGuiGraphics graphics, int mouseX, int mouseY, float delta) {
            this.host.extractRenderState(graphics.vanilla(), -1, -1, delta);
            super.extractRenderState(graphics, mouseX, mouseY, delta);
        }

        /** A click outside the panel closes the menu. */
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
