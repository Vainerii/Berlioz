package vai.berlioz.client;

import net.fabricmc.api.ClientModInitializer;
import vai.berlioz.Berlioz;
import vai.berlioz.client.config.BerliozConfig;
import vai.berlioz.client.gui.MusicPlayerOverlay;
import vai.berlioz.client.gui.SoundOptionsButton;
import vai.berlioz.client.input.BerliozKeys;
import vai.berlioz.client.music.loader.ExternalMusicManager;
import vai.berlioz.client.network.BerliozClientNetwork;
import vai.berlioz.client.network.ServerTrustManager;
import vai.berlioz.client.worldedit.WorldEditTracker;

/**
 * Client entry point. Loads the config, then registers networking, server trust, music manager,
 * key bindings, overlay, sound options button and WorldEdit tracking.
 */
public class BerliozClient implements ClientModInitializer {

	@Override
	public void onInitializeClient() {
		BerliozConfig.HANDLER.load();
		BerliozClientNetwork.init(Berlioz.MOD_VERSION);
		ServerTrustManager.register();
		ExternalMusicManager.register();
		BerliozKeys.register();
		MusicPlayerOverlay.register();
		SoundOptionsButton.register();
		WorldEditTracker.register();
	}
}
