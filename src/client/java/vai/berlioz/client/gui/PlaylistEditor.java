package vai.berlioz.client.gui;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import java.util.function.Supplier;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import vai.berlioz.client.music.loader.Playlist;
import vai.berlioz.client.music.loader.PlaylistImporter;
import vai.berlioz.client.music.loader.SavedPlaylists;
import vai.berlioz.client.music.loader.UrlCleaner;

final class PlaylistEditor {
    static final int UNLIMITED = Integer.MAX_VALUE;

    private final Screen host;
    private final Supplier<Playlist> target;
    private final int maxTracks;
    private final String clearMessageKey;
    private final Runnable beforeReplace;
    private final Consumer<String> afterSingleAdd;

    PlaylistEditor(Screen host, Supplier<Playlist> target, int maxTracks, String clearMessageKey,
            Runnable beforeReplace, Consumer<String> afterSingleAdd) {
        this.host = host;
        this.target = target;
        this.maxTracks = maxTracks;
        this.clearMessageKey = clearMessageKey;
        this.beforeReplace = beforeReplace;
        this.afterSingleAdd = afterSingleAdd;
    }

    void submit(String url) {
        if (url.isEmpty()) return;
        PlaylistImporter.Kind kind = PlaylistImporter.detect(url);
        if (kind == PlaylistImporter.Kind.NONE) {
            addSingle(url);
        } else {
            openImportDialog(url, kind);
        }
    }

    void askClear() {
        Playlist playlist = this.target.get();
        if (playlist.isEmpty()) return;
        open(new ChoiceScreen(this.host,
                Component.translatable("berlioz.playlist.clear.title"),
                Component.translatable(this.clearMessageKey, playlist.size()),
                List.of(
                        new ChoiceScreen.Choice(Component.translatable("berlioz.playlist.clear.confirm"), () -> {
                            this.beforeReplace.run();
                            this.target.get().clear();
                            back();
                        }),
                        new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"), this::back))));
    }

    private void addSingle(String rawUrl) {
        if (this.target.get().size() >= this.maxTracks) {
            showFull();
            return;
        }
        String url = UrlCleaner.clean(rawUrl);
        if (url.length() > UrlCleaner.MAX_URL_LENGTH) {
            open(new ChoiceScreen(this.host, Component.translatable("berlioz.playlist.title"),
                    Component.translatable("berlioz.playlist.urlTooLong", UrlCleaner.MAX_URL_LENGTH),
                    List.of(new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.ok"), this::back))));
            return;
        }
        this.target.get().addMusic(url);
        this.afterSingleAdd.accept(url);
    }

    private void showFull() {
        open(new ChoiceScreen(this.host,
                Component.translatable("berlioz.playlist.title"),
                Component.translatable("berlioz.playlist.full", this.maxTracks),
                List.of(new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.ok"), this::back))));
    }

    private void openImportDialog(String url, PlaylistImporter.Kind kind) {
        boolean withVideoOnly = kind == PlaylistImporter.Kind.VIDEO_IN_PLAYLIST;
        ChoiceScreen dialog = new ChoiceScreen(this.host,
                Component.translatable("berlioz.import.title"),
                Component.translatable("berlioz.import.loading"),
                importChoices(url, null, withVideoOnly));
        open(dialog);
        PlaylistImporter.fetch(url, result -> {
            if (Minecraft.getInstance().screen != dialog) return;  // cancelled meanwhile
            dialog.update(foundMessage(result), importChoices(url, result, withVideoOnly));
        }, error -> {
            if (Minecraft.getInstance().screen != dialog) return;
            dialog.update(Component.translatable("berlioz.import.failed", error),
                    importChoices(url, null, withVideoOnly));
        });
    }

    private Component foundMessage(PlaylistImporter.Result result) {
        String name = result.title().isEmpty() ? "Playlist" : result.title();
        return withLimitNote(Component.translatable("berlioz.import.found", name, result.entries().size()),
                result.entries().size());
    }

    private Component withLimitNote(Component message, int found) {
        if (this.maxTracks == UNLIMITED) return message;
        int mergeKept = Math.min(found, Math.max(0, this.maxTracks - this.target.get().size()));
        int replaceKept = Math.min(found, this.maxTracks);
        if (mergeKept == found && replaceKept == found) return message;
        return message.copy().append(" ").append(Component.translatable("berlioz.import.limit",
                this.maxTracks, mergeKept, replaceKept));
    }

    private List<ChoiceScreen.Choice> importChoices(String url, PlaylistImporter.Result result,
            boolean withVideoOnly) {
        boolean ready = result != null;
        List<ChoiceScreen.Choice> choices = new ArrayList<>();
        choices.add(new ChoiceScreen.Choice(Component.translatable("berlioz.import.merge"), ready, () -> {
            Playlist playlist = this.target.get();
            playlist.addResolvedAll(capped(result.entries(), this.maxTracks - playlist.size()));
            back();
        }));
        choices.add(new ChoiceScreen.Choice(Component.translatable("berlioz.import.replace"), ready, () -> {
            this.beforeReplace.run();
            Playlist playlist = this.target.get();
            playlist.clear();
            playlist.addResolvedAll(capped(result.entries(), this.maxTracks));
            back();
        }));
        if (withVideoOnly) {
            choices.add(new ChoiceScreen.Choice(Component.translatable("berlioz.import.videoOnly"), () -> {
                back();
                addSingle(url);
            }));
        }
        choices.add(new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"), this::back));
        return choices;
    }

    void askSave() {
        open(new NameInputScreen(this.host, Component.translatable("berlioz.playlists.save.title"), "",
                Component.translatable("berlioz.playlists.save"),
                // a root playlist with that name can be overwritten ; a root folder with that name blocks it
                name -> !name.isEmpty() && (SavedPlaylists.findInRoot(name) != null
                        || !SavedPlaylists.nameTaken(SavedPlaylists.root(), name, null)),
                name -> {
                    SavedPlaylists.Item existing = SavedPlaylists.findInRoot(name);
                    if (existing == null) {
                        SavedPlaylists.createPlaylist(SavedPlaylists.root(), name, this.target.get());
                        back();
                        return;
                    }
                    Runnable save = () -> {
                        SavedPlaylists.save(existing, this.target.get());
                        back();
                    };
                    open(new ChoiceScreen(this.host, Component.translatable("berlioz.playlists.overwrite.title"),
                            Component.translatable("berlioz.playlists.overwrite.message", name),
                            List.of(new ChoiceScreen.Choice(Component.translatable("berlioz.import.replace"), save),
                                    new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"),
                                            this::back))));
                }));
    }

    void askLoad() {
        open(PlaylistPickerScreen.playlists(this.host, Component.translatable("berlioz.playlists.load.title"), item -> {
            String name = item.name();
            Playlist saved = SavedPlaylists.load(item);
            Runnable replace = () -> {
                this.beforeReplace.run();
                Playlist playlist = this.target.get();
                playlist.clear();
                playlist.addCopies(saved, this.maxTracks);
                back();
            };
            if (this.target.get().isEmpty()) {
                replace.run();
                return;
            }
            open(new ChoiceScreen(this.host, Component.translatable("berlioz.playlists.load.title"),
                    withLimitNote(Component.translatable("berlioz.import.found", name, saved.size()), saved.size()),
                    List.of(
                            new ChoiceScreen.Choice(Component.translatable("berlioz.import.merge"), () -> {
                                Playlist playlist = this.target.get();
                                playlist.addCopies(saved, this.maxTracks - playlist.size());
                                back();
                            }),
                            new ChoiceScreen.Choice(Component.translatable("berlioz.import.replace"), replace),
                            new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"), this::back))));
        }));
    }

    private static List<PlaylistImporter.Entry> capped(List<PlaylistImporter.Entry> entries, int room) {
        int keep = Math.max(0, Math.min(entries.size(), room));
        return keep == entries.size() ? entries : entries.subList(0, keep);
    }

    private static void open(Screen screen) {
        Minecraft.getInstance().setScreen(screen);
    }

    private void back() {
        Minecraft.getInstance().setScreen(this.host);
    }
}
