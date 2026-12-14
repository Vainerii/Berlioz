package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import net.minecraft.client.renderer.RenderPipelines;
import net.minecraft.resources.Identifier;
import vai.berlioz.client.config.BerliozConfig;

/**
 * GUI icons, always drawn at their texture size so every pixel stays sharp. Each constant carries its sprite
 * and its size in GUI units (px of the texture); icons created from a name also have a legacy variant
 * used when {@code BerliozConfig.legacyIcons} is set.
 */
enum GuiIcon {
    MENU("menu", 8, 5),
    FOLDER_OPEN("folder_open", 9, 7),
    PLAYLIST_ADD("playlist_add", 9, 7),
    PLAYLIST_REMOVE("playlist_remove", 9, 7),
    SAVE("save", 8, 8),
    PREVIOUS("previous", 7, 7),
    PLAY("play", 5, 8),
    PAUSE("pause", 9, 8),
    STOP("stop", 6, 6),
    NEXT("next", 7, 7),
    RANDOM("random", 7, 7),
    REPEAT("repeat", 8, 8),
    REPEAT_ONE("repeat_one", 8, 8),
    LINK("link", 10, 10),
    VOLUME_UP("volume_up", 10, 9),
    VOLUME_OFF("volume_off", 10, 9),
    MOVE_UP("move_up", 7, 4),
    MOVE_DOWN("move_down", 7, 4),
    REMOVE("remove", 7, 7),
    TELEPORT("teleport", 9, 9),
    EDIT("edit", 8, 8),
    HELP(Identifier.withDefaultNamespace("icon/chat_modified"), 9, 9);

    private final Identifier sprite;
    /** Alternative sprite used when legacy icons are enabled; null if the icon has none. */
    private final Identifier legacySprite;
    private final int width;
    private final int height;

    /** Icon whose sprites are {@code berlioz:icon/<name>} and {@code berlioz:icon_legacy/<name>}. */
    GuiIcon(String name, int width, int height) {
        this(Identifier.fromNamespaceAndPath("berlioz", "icon/" + name),
                Identifier.fromNamespaceAndPath("berlioz", "icon_legacy/" + name), width, height);
    }

    /** Icon with a single sprite and no legacy variant. */
    GuiIcon(Identifier sprite, int width, int height) {
        this(sprite, null, width, height);
    }

    GuiIcon(Identifier sprite, Identifier legacySprite, int width, int height) {
        this.sprite = sprite;
        this.legacySprite = legacySprite;
        this.width = width;
        this.height = height;
    }

    int width() {
        return this.width;
    }

    int height() {
        return this.height;
    }

    /** Draws the icon centered in the given box. */
    void draw(SpruceGuiGraphics g, int x, int y, int boxW, int boxH) {
        draw(g, x, y, boxW, boxH, 0xffffffff);
    }

    /**
     * Draws the icon centered in the given box, multiplied by an ARGB tint. The legacy sprite, when enabled
     * and available, is drawn as a square of the icon's larger dimension.
     */
    void draw(SpruceGuiGraphics g, int x, int y, int boxW, int boxH, int tint) {
        if (this.legacySprite != null && BerliozConfig.get().legacyIcons) {
            int size = Math.max(this.width, this.height);
            g.blitSprite(RenderPipelines.GUI_TEXTURED, this.legacySprite,
                    x + (boxW - size) / 2, y + (boxH - size) / 2, size, size, tint);
            return;
        }
        g.blitSprite(RenderPipelines.GUI_TEXTURED, this.sprite,
                x + (boxW - this.width) / 2, y + (boxH - this.height) / 2, this.width, this.height, tint);
    }
}
