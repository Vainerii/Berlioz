package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.render.SpruceGuiGraphics;
import dev.lambdaurora.spruceui.widget.AbstractSpruceWidget;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import net.minecraft.client.Minecraft;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.Style;
import vai.berlioz.client.music.loader.Playlist;
import vai.berlioz.client.music.loader.SavedPlaylists;

/**
 * Folder navigation state over {@link SavedPlaylists}, shared by the playlist screens. Tracks the folder trail,
 * the filtered children of the current folder, and builds the list rows. The list shows a ".." row first when not at
 * the root, so row indices are offset by one there.
 */
final class PlaylistBrowser {
    /** Label of the row that goes to the parent folder. */
    private static final String UP = "..";

    /** Folders from the root to the current folder; never empty. */
    private final List<SavedPlaylists.Item> trail = new ArrayList<>();
    private final Predicate<SavedPlaylists.Item> filter;
    /** Filtered children of the current folder, as of the last {@link #refresh()}. */
    private List<SavedPlaylists.Item> items = List.of();

    /** Creates a browser at the root; only children accepted by {@code filter} are listed. */
    PlaylistBrowser(Predicate<SavedPlaylists.Item> filter) {
        this.filter = filter;
        this.trail.add(SavedPlaylists.root());
    }

    SavedPlaylists.Item current() {
        return this.trail.getLast();
    }

    boolean atRoot() {
        return this.trail.size() == 1;
    }

    /** Reloads the children of the current folder from {@link SavedPlaylists} and applies the filter. */
    void refresh() {
        List<SavedPlaylists.Item> out = new ArrayList<>();
        for (SavedPlaylists.Item item : SavedPlaylists.children(current())) {
            if (this.filter.test(item)) out.add(item);
        }
        this.items = out;
    }

    void enter(SavedPlaylists.Item folder) {
        this.trail.add(folder);
        refresh();
    }

    /** Goes to the parent folder; does nothing at the root (but still refreshes). */
    void up() {
        if (!atRoot()) this.trail.removeLast();
        refresh();
    }

    /** Returns whether the list row at {@code index} is the ".." row. */
    boolean isUpRow(int index) {
        return !atRoot() && index == 0;
    }

    /** Returns the item shown at list row {@code index} (accounting for the ".." row), or null if none. */
    SavedPlaylists.Item at(int index) {
        int i = index - (atRoot() ? 0 : 1);
        return i >= 0 && i < this.items.size() ? this.items.get(i) : null;
    }

    /** Returns the display path of the current folder, e.g. "Root / A / B". */
    String path() {
        StringBuilder sb = new StringBuilder(Component.translatable("berlioz.playlists.root").getString());
        for (int i = 1; i < this.trail.size(); i++) sb.append(" / ").append(this.trail.get(i).name());
        return sb.toString();
    }

    /**
     * Builds the list rows: the ".." row (when not at the root), a placeholder if the root is empty, then one row
     * per item with a track/folder count detail.
     *
     * @param selected         item to highlight, may be null
     * @param selectedPlaylist live copy of the selected playlist, used for an up-to-date track count; may be null
     */
    List<SimpleListView.Row> rows(SavedPlaylists.Item selected, Playlist selectedPlaylist) {
        List<SimpleListView.Row> out = new ArrayList<>();
        if (!atRoot()) out.add(new SimpleListView.Row(UP, "", false));
        if (atRoot() && this.items.isEmpty()) {
            out.add(new SimpleListView.Row(Component.translatable("berlioz.playlists.none").getString(), "", false));
            return out;
        }
        for (SavedPlaylists.Item item : this.items) {
            boolean isSelected = item.equals(selected);
            if (item.isFolder()) {
                out.add(new SimpleListView.Row(item.name(), PlaylistBrowser.folderDetail(item), isSelected, GuiIcon.FOLDER_OPEN));
            } else {
                int count = isSelected && selectedPlaylist != null ? selectedPlaylist.size() : item.count();
                String detail = count == 0 ? Component.translatable("berlioz.playlists.empty").getString()
                        : Component.translatable("berlioz.ambient.tracks", count).getString();
                out.add(new SimpleListView.Row(item.name(), detail, isSelected));
            }
        }
        return out;
    }

    private static String folderDetail(SavedPlaylists.Item folder) {
        List<String> parts = new ArrayList<>();
        if (folder.count() > 0) {
            parts.add(Component.translatable("berlioz.playlists.folder.playlists", folder.count()).getString());
        }
        if (folder.subFolders() > 0) {
            parts.add(Component.translatable("berlioz.playlists.folder.folders", folder.subFolders()).getString());
        }
        return parts.isEmpty() ? Component.translatable("berlioz.playlists.empty").getString() : String.join(", ", parts);
    }

    /** Non-interactive widget that draws the browser's current path, truncated to its width. */
    static final class PathLine extends AbstractSpruceWidget {
        private final PlaylistBrowser browser;

        PathLine(Position position, int w, PlaylistBrowser browser) {
            super(position);
            this.width = w;
            this.height = (int) Math.ceil(Minecraft.getInstance().font.lineHeight * GuiStyle.TEXT_SCALE);
            this.browser = browser;
            this.setActive(false);
        }

        @Override
        protected void extractWidgetRenderState(SpruceGuiGraphics g, int mx, int my, float d) {
            TextFit.draw(g, Minecraft.getInstance().font, this.browser.path(), Style.EMPTY.withFont(GuiStyle.font()),
                    this.getX(), this.getY(), this.getWidth(), GuiStyle.TEXT_SCALE, GuiStyle.TEXT_DIM, false, mx, my);
        }
    }
}
