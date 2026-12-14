package vai.berlioz.client.input;

import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keymapping.v1.KeyMappingHelper;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import org.lwjgl.glfw.GLFW;
import vai.berlioz.client.ModMenuIntegration;
import vai.berlioz.client.gui.AmbientZoneScreen;
import vai.berlioz.client.gui.MusicPlaylistScreen;
import vai.berlioz.client.network.BerliozClientNetwork;

/**
 * Client key bindings. Currently a single key (default M) that opens the mod's interface.
 */
public final class BerliozKeys {

    private static final KeyMapping OPEN_PLAYLIST = new KeyMapping(
            "berlioz.key.openPlaylist", GLFW.GLFW_KEY_M, KeyMapping.Category.MISC);

    private BerliozKeys() {}

    /** Registers the key mapping and polls it at the end of each client tick. */
    public static void register() {
        KeyMappingHelper.registerKeyMapping(OPEN_PLAYLIST);
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (OPEN_PLAYLIST.consumeClick()) {
                openInterface(client);
            }
        });
    }

    /**
     * Opens the screen matching the player's server permissions: playlist screen, else ambient zone screen,
     * else the settings screen. Does nothing outside a world.
     */
    private static void openInterface(Minecraft client) {
        if (client.player == null) return;
        Screen parent = client.screen;
        if (BerliozClientNetwork.hasPlaylistPermission()) {
            client.setScreen(new MusicPlaylistScreen(parent));
        } else if (BerliozClientNetwork.hasAmbientPermission()) {
            client.setScreen(new AmbientZoneScreen(parent));
        } else {
            client.setScreen(ModMenuIntegration.createConfigScreen(parent));
        }
    }
}
