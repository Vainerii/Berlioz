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
import net.minecraft.resources.Identifier;
import vai.berlioz.client.music.loader.Playlist;
import vai.berlioz.client.music.loader.SavedPlaylists;

final class PlaylistBrowser {
    private static final Identifier FOLDER_ICON = Identifier.fromNamespaceAndPath("berlioz", "icon/folder_open");
    private static final String UP = "..";

    private final List<SavedPlaylists.Item> trail = new ArrayList<>();
    private final Predicate<SavedPlaylists.Item> filter;
    private List<SavedPlaylists.Item> items = List.of();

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

    void up() {
        if (!atRoot()) this.trail.removeLast();
        refresh();
    }

    boolean isUpRow(int index) {
        return !atRoot() && index == 0;
    }

    SavedPlaylists.Item at(int index) {
        int i = index - (atRoot() ? 0 : 1);
        return i >= 0 && i < this.items.size() ? this.items.get(i) : null;
    }

    String path() {
        StringBuilder sb = new StringBuilder(Component.translatable("berlioz.playlists.root").getString());
        for (int i = 1; i < this.trail.size(); i++) sb.append(" / ").append(this.trail.get(i).name());
        return sb.toString();
    }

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
                out.add(new SimpleListView.Row(item.name(), PlaylistBrowser.folderDetail(item), isSelected, FOLDER_ICON));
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
            TextFit.draw(g, Minecraft.getInstance().font, this.browser.path(), Style.EMPTY.withFont(GuiStyle.FONT),
                    this.getX(), this.getY(), this.getWidth(), GuiStyle.TEXT_SCALE, GuiStyle.TEXT_DIM, false, mx, my);
        }
    }
}
