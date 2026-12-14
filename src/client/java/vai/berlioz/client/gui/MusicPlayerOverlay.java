package vai.berlioz.client.gui;

import dev.isxander.yacl3.gui.YACLScreen;
import dev.lambdaurora.spruceui.Position;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.rendering.v1.hud.HudElementRegistry;
import net.fabricmc.fabric.api.client.screen.v1.ScreenEvents;
import net.fabricmc.fabric.api.client.screen.v1.ScreenMouseEvents;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.ChatScreen;
import net.minecraft.network.chat.FontDescription;
import net.minecraft.resources.Identifier;
import vai.berlioz.client.config.BerliozConfig;
import vai.berlioz.client.music.loader.ExternalMusicManager;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * Singleton that owns the {@link MusicPlayerWidget} and displays it as a HUD element and over some screens,
 * according to the configured display mode, style and corner. Also forwards mouse events on those screens
 * to the widget.
 */
public final class MusicPlayerOverlay {
    public static final MusicPlayerOverlay INSTANCE = new MusicPlayerOverlay();

    private static final Identifier HUD_ID = Identifier.fromNamespaceAndPath("berlioz", "music_player");
    /** Distance between the widget and the screen edges, in GUI pixels. */
    private static final int MARGIN = 4;

    /** Lazily (re)built by {@link #ensureWidget(Minecraft)}; null until first shown. */
    private MusicPlayerWidget widget;
    /** Style, font and position the current widget was built with; a change triggers a rebuild. */
    private BerliozConfig.Style builtStyle;
    private FontDescription builtFont;
    private int lastX = Integer.MIN_VALUE;
    private int lastY = Integer.MIN_VALUE;

    private MusicPlayerOverlay() {}

    /**
     * Registers the per-tick widget refresh, the HUD element, and (for every screen being initialized) mouse
     * hooks that give the widget priority over the screen when it is displayed over it.
     * A click/drag/scroll consumed by the widget is cancelled for the screen; releases are always passed on.
     */
    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(_ -> {
            if (INSTANCE.widget != null) INSTANCE.widget.tick();
        });
        HudElementRegistry.addLast(HUD_ID, INSTANCE::onHudRender);

        ScreenEvents.BEFORE_INIT.register((_, screen, _, _) -> {
            ScreenMouseEvents.allowMouseClick(screen).register((_, event) -> {
                if (INSTANCE.widget == null || !INSTANCE.shownOverScreen()) return true;
                return !INSTANCE.widget.mouseClicked(event, false);
            });
            ScreenMouseEvents.allowMouseDrag(screen).register((_, event, dx, dy) -> {
                if (INSTANCE.widget == null || !INSTANCE.shownOverScreen()) return true;
                return !INSTANCE.widget.mouseDragged(event, dx, dy);
            });
            ScreenMouseEvents.allowMouseRelease(screen).register((_, event) -> {
                if (INSTANCE.widget != null && INSTANCE.shownOverScreen()) {
                    INSTANCE.widget.mouseReleased(event);
                }
                return true;
            });
            ScreenMouseEvents.allowMouseScroll(screen).register((_, mouseX, mouseY, scrollX, scrollY) -> {
                if (INSTANCE.widget == null || !INSTANCE.shownOverScreen()) return true;
                return !INSTANCE.widget.mouseScrolled(mouseX, mouseY, scrollX, scrollY);
            });
        });
    }

    /** Draws the widget on the in-game HUD (no screen open) when the display mode is ALWAYS; mouse is (-1, -1). */
    private void onHudRender(GuiGraphicsExtractor graphics, DeltaTracker deltaTracker) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.screen != null) return;
        if (BerliozConfig.get().show != BerliozConfig.DisplayMode.ALWAYS) return;
        if (!baseVisible()) return;
        MusicPlayerWidget w = ensureWidget(mc);
        w.extractRenderState(graphics, -1, -1, deltaTracker.getGameTimeDeltaPartialTick(false));
    }

    /** Draws the widget over the current screen if {@link #shownOverScreen()} allows it; called by the screen layer. */
    public void onScreenRender(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float delta) {
        if (!shownOverScreen()) return;
        MusicPlayerWidget w = ensureWidget(Minecraft.getInstance());
        w.extractRenderState(graphics, mouseX, mouseY, delta);
    }

    /**
     * Returns whether the player may be shown at all: display mode is not NEVER, the server supports Berlioz,
     * and (if "hide when idle" is set) external music is active.
     */
    private boolean baseVisible() {
        BerliozConfig cfg = BerliozConfig.get();
        if (cfg.show == BerliozConfig.DisplayMode.NEVER) return false;
        if (!BerliozClientNetwork.isServerSupported()) return false;
        return !cfg.hideWhenIdle || ExternalMusicManager.getInstance().isActive();
    }

    /**
     * Returns whether the widget is displayed (and interactive) over the current screen: never over the playlist,
     * ambient zone and YACL config screens; in ALWAYS mode over any other screen; in CHAT mode only over the chat.
     */
    private boolean shownOverScreen() {
        if (!baseVisible()) return false;
        var screen = Minecraft.getInstance().screen;
        if (screen instanceof MusicPlaylistScreen || screen instanceof AmbientZoneScreen
                || screen instanceof YACLScreen) {
            return false;
        }
        BerliozConfig.DisplayMode mode = BerliozConfig.get().show;
        return mode == BerliozConfig.DisplayMode.ALWAYS
                || (mode == BerliozConfig.DisplayMode.CHAT && screen instanceof ChatScreen);
    }

    /**
     * Returns the widget, rebuilding it when the configured style, GUI font or computed position (screen size,
     * corner) changed since it was built.
     */
    private MusicPlayerWidget ensureWidget(Minecraft mc) {
        BerliozConfig cfg = BerliozConfig.get();
        int w = MusicPlayerWidget.widthFor(cfg.style);
        int h = MusicPlayerWidget.heightFor(cfg.style);
        int screenW = mc.getWindow().getGuiScaledWidth();
        int screenH = mc.getWindow().getGuiScaledHeight();

        int x = switch (cfg.position) {
            case TOP_LEFT -> MARGIN;
            case TOP_RIGHT, BOTTOM_RIGHT -> screenW - w - MARGIN;
        };
        int y = switch (cfg.position) {
            case TOP_LEFT, TOP_RIGHT -> MARGIN;
            case BOTTOM_RIGHT -> screenH - h - MARGIN;
        };

        FontDescription font = GuiStyle.font();
        if (this.widget == null || this.builtStyle != cfg.style || !font.equals(this.builtFont)
                || x != this.lastX || y != this.lastY) {
            this.widget = new MusicPlayerWidget(Position.of(x, y), cfg.style);
            this.builtStyle = cfg.style;
            this.builtFont = font;
            this.lastX = x;
            this.lastY = y;
        }
        return this.widget;
    }
}
