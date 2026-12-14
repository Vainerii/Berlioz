package vai.berlioz;

import net.fabricmc.api.ModInitializer;
import net.fabricmc.loader.api.FabricLoader;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Common mod entry point; also holds the mod id, version and logger shared by client code. */
public class Berlioz implements ModInitializer {
	public static final String MOD_ID = "berlioz";

	/** Version from the Fabric metadata, or {@code "unknown"} if the container is missing. */
	public static final String MOD_VERSION = FabricLoader.getInstance()
			.getModContainer(MOD_ID)
			.map(container -> container.getMetadata().getVersion().getFriendlyString())
			.orElse("unknown");

	public static final Logger LOGGER = LoggerFactory.getLogger(MOD_ID);

	@Override
	public void onInitialize() {
		LOGGER.info("Berlioz {} initialized.", MOD_VERSION);
	}
}
