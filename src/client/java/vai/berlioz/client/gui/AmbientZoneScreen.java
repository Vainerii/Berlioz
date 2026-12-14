package vai.berlioz.client.gui;

import dev.lambdaurora.spruceui.Position;
import dev.lambdaurora.spruceui.screen.SpruceScreen;
import java.util.List;
import java.util.Locale;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphicsExtractor;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.input.KeyEvent;
import net.minecraft.network.chat.Component;
import vai.berlioz.client.music.loader.AmbientZoneData;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * Ambient zone editor page. Hosts a {@link MusicAmbientWidget} full-screen and wires it to
 * {@link BerliozClientNetwork} (zone list requests, save, delete) and to the vanilla {@code tp} command.
 * Zones near the player are re-requested periodically while the screen is open.
 */
public class AmbientZoneScreen extends SpruceScreen {

    /** Radius in blocks around the player within which zones are requested from the server. */
    private static final int NEARBY_RADIUS = 2000;
    /** Ticks to wait after a teleport before re-requesting zones, so the server has time to move the player. */
    private static final int TP_REFRESH_TICKS = 10;
    /** Ticks between periodic zone list requests (100 ticks = ~5 s). */
    private static final int REFRESH_TICKS = 100;

    private final Screen parent;
    private MusicAmbientWidget widget;
    /** Maximum number of tracks in a zone playlist. */
    private static final int MAX_ZONE_TRACKS = 100;

    /** Edit state kept across {@link #rebuildWidgets()} calls. */
    private final ZoneEditState state = new ZoneEditState();
    /** Ticks since the last zone list request. */
    private int tickCounter = 0;
    /** Current search text sent as the name filter of zone requests. */
    private String nameFilter = "";
    /** Remaining ticks before the post-teleport refresh; negative when no refresh is pending. */
    private int refreshAfterTp = -1;

    public AmbientZoneScreen(Screen parent) {
        super(Component.translatable("berlioz.ambient.title"));
        this.parent = parent;
    }

    /** Builds the widget and binds its callbacks, then requests the zone list. */
    @Override
    protected void init() {
        super.init();
        this.widget = new MusicAmbientWidget(Position.of(0, 0), this.width, this.height, this.state);
        PlaylistEditor editor = new PlaylistEditor(this, () -> this.state.working, MAX_ZONE_TRACKS,
                "berlioz.ambient.clear.message", () -> { }, _ -> { });
        this.widget.onSubmitUrl = editor::submit;
        this.widget.onClearPlaylist = editor::askClear;
        this.widget.onSavePlaylist = editor::askSave;
        this.widget.onLoadPlaylist = editor::askLoad;
        this.widget.onOpenMenu = (mx, my) -> BerliozMenu.open(this, this.parent, BerliozMenu.Page.AMBIENT, mx, my,
                this.widget::discardChangesThen);
        this.widget.onSave = zone -> {
            if (BerliozClientNetwork.saveZone(zone)) return true;
            this.minecraft.setScreen(new ChoiceScreen(this, Component.translatable("berlioz.ambient.tooBig.title"),
                    Component.translatable("berlioz.ambient.tooBig.message"),
                    java.util.List.of(new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.ok"),
                            () -> this.minecraft.setScreen(this)))));
            return false;
        };
        this.widget.onRefresh = this::rebuildWidgets;
        this.widget.onConfirm = this::confirm;
        this.widget.onDelete = BerliozClientNetwork::deleteZone;
        this.widget.onTp = zone -> {
            AmbientZoneScreen.teleportToZone(zone);
            this.refreshAfterTp = TP_REFRESH_TICKS;
        };
        this.widget.onSearchChanged = text -> {
            this.nameFilter = text.strip();
            requestZones();
        };
        this.widget.setSearchText(this.nameFilter);
        this.addRenderableWidget(this.widget);
        requestZones();
    }

    /**
     * Runs the post-teleport and periodic zone refreshes, and rebuilds the layout when the number of zones
     * containing the player changes.
     */
    @Override
    public void tick() {
        super.tick();
        if (this.refreshAfterTp >= 0 && --this.refreshAfterTp < 0) {
            this.tickCounter = 0;
            requestZones();
        }
        if (this.widget != null && this.widget.priorityRows()
                != MusicAmbientWidget.priorityRows(BerliozClientNetwork.getZonesHere().size())) {
            this.rebuildWidgets();
        }
        if (++this.tickCounter >= REFRESH_TICKS) {
            this.tickCounter = 0;
            requestZones();
        }
    }

    /** Requests nearby zones matching the name filter; does nothing without the ambient permission. */
    private void requestZones() {
        if (BerliozClientNetwork.hasAmbientPermission()) {
            BerliozClientNetwork.requestZoneList(NEARBY_RADIUS, this.nameFilter);
        }
    }

    /** Teleports the player to a zone's center by sending a {@code tp} command (needs server-side permission). */
    private static void teleportToZone(AmbientZoneData zone) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null || mc.getConnection() == null) {
            return;
        }
        mc.getConnection().sendCommand(String.format(Locale.ROOT, "tp @s %.2f %.2f %.2f",
                zone.centerX(), zone.centerY(), zone.centerZ()));
    }

    @Override
    public boolean keyPressed(KeyEvent event) {
        if (event.isEscape() && TrackListWidget.cancelActiveRename()) return true;
        return super.keyPressed(event);
    }

    @Override
    public boolean isPauseScreen() {
        return false;
    }

    /** Draws nothing so the world stays visible behind the page. */
    @Override
    public void extractBackground(GuiGraphicsExtractor graphics, int mouseX, int mouseY, float deltaTracker) {}

    /** Closes the page after the widget has handled unsaved changes. */
    @Override
    public void onClose() {
        this.widget.discardChangesThen(() -> this.minecraft.setScreen(this.parent));
    }

    /** Shows a confirm/cancel dialog; both choices return here, and confirming first runs {@code onConfirm}. */
    private void confirm(Component title, Component message, Component confirmLabel, Runnable onConfirm) {
        ChoiceScreen[] dialog = new ChoiceScreen[1];
        dialog[0] = new ChoiceScreen(this, title, message, List.of(
                new ChoiceScreen.Choice(confirmLabel, () -> {
                    onConfirm.run();
                    if (this.minecraft.screen == dialog[0]) this.minecraft.setScreen(this);
                }),
                new ChoiceScreen.Choice(Component.translatable("berlioz.dialog.cancel"),
                        () -> this.minecraft.setScreen(this))));
        this.minecraft.setScreen(dialog[0]);
    }
}
