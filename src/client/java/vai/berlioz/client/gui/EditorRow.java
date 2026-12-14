package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import net.minecraft.network.chat.Component;

/** Builds the row under a playlist: an "Add to playlist" button followed by square Clear, Save and Load icon buttons. */
final class EditorRow {
    /** Space between the buttons, in GUI units. */
    private static final int GAP = 2;

    private EditorRow() {}

    /**
     * Adds the row to the container. The add button takes the width left by the icon buttons; each icon button
     * is {@code h} x {@code h} and is skipped when its callback is null.
     *
     * @param x position relative to the container
     * @param w total row width, in GUI units
     */
    static void add(SpruceContainerWidget container, int x, int y, int w, int h,
                    Runnable onAdd, Runnable onClear, Runnable onSave, Runnable onLoad) {
        Runnable[] icons = {onClear, onSave, onLoad};
        GuiIcon[] sprites = {GuiIcon.PLAYLIST_REMOVE, GuiIcon.SAVE, GuiIcon.FOLDER_OPEN};
        String[] tips = {"clear", "save", "load"};
        int iconCount = 0;
        for (Runnable r : icons) {
            if (r != null) iconCount++;
        }
        int addW = w - iconCount * (h + GAP);
        container.addChild(new WideButton(Position.of(container, x, y), addW, h,
                Component.translatable("berlioz.playlist.add"), GuiIcon.PLAYLIST_ADD, onAdd));
        int ix = x + addW + GAP;
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] == null) continue;
            container.addChild(new WideButton(Position.of(container, ix, y), h, h, Component.empty(), sprites[i], icons[i])
                    .tooltip(Component.translatable("berlioz.tip." + tips[i])));
            ix += h + GAP;
        }
    }
}
