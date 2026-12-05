package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.widget.container.SpruceContainerWidget;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.Identifier;

/** The row under a playlist : [Add to playlist] then buttons Clear, Save, Load */
final class EditorRow {
    private static final Identifier ICON_ADD = Identifier.fromNamespaceAndPath("berlioz", "icon/playlist_add");
    private static final Identifier ICON_CLEAR = Identifier.fromNamespaceAndPath("berlioz", "icon/playlist_remove");
    private static final Identifier ICON_SAVE = Identifier.fromNamespaceAndPath("berlioz", "icon/save");
    private static final Identifier ICON_LOAD = Identifier.fromNamespaceAndPath("berlioz", "icon/folder_open");
    private static final int GAP = 2;

    private EditorRow() {}

    static void add(SpruceContainerWidget container, int x, int y, int w, int h,
                    Runnable onAdd, Runnable onClear, Runnable onSave, Runnable onLoad) {
        Runnable[] icons = {onClear, onSave, onLoad};
        Identifier[] sprites = {ICON_CLEAR, ICON_SAVE, ICON_LOAD};
        int iconCount = 0;
        for (Runnable r : icons) {
            if (r != null) iconCount++;
        }
        int addW = w - iconCount * (h + GAP);
        container.addChild(new WideButton(Position.of(container, x, y), addW, h,
                Component.translatable("berlioz.playlist.add"), ICON_ADD, onAdd));
        int ix = x + addW + GAP;
        for (int i = 0; i < icons.length; i++) {
            if (icons[i] == null) continue;
            container.addChild(new WideButton(Position.of(container, ix, y), h, h, Component.empty(), sprites[i], icons[i]));
            ix += h + GAP;
        }
    }
}
