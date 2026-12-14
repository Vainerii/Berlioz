package vai.berlioz.client.config;

import dev.isxander.yacl3.config.v2.api.ConfigClassHandler;
import dev.isxander.yacl3.config.v2.api.SerialEntry;
import dev.isxander.yacl3.config.v2.api.serializer.GsonConfigSerializerBuilder;
import java.util.ArrayList;
import java.util.List;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.resources.Identifier;

/**
 * YACL-backed client configuration, persisted as {@code config/berlioz/config.json}.
 * Holds volumes, player widget settings, streaming source switches and per-server trust lists.
 * Access the loaded instance through {@link #get()}.
 */
public class BerliozConfig {

    /** When the player widget is shown. */
    public enum DisplayMode { ALWAYS, CHAT, NEVER }

    /** Screen corner the player widget is anchored to. */
    public enum Corner { TOP_LEFT, TOP_RIGHT, BOTTOM_RIGHT }

    /** Player widget layout. */
    public enum Style { COMPLETE, MINIMAL }

    /** Whether a server may make this client stream external audio. */
    public enum ServerTrust { ASK, ALLOW, BLOCK }

    /** Font family used by the mod's GUI. */
    public enum Typeface {
        INTER("inter"), JERSEY("jersey"), MINECRAFT("minecraft"),
        // Not offered in the settings screen, can still be set by hand in the config file
        CARLITO("classic");

        /** Short font id, also used as the suffix of the typeface translation key. */
        private final String id;

        Typeface(String id) {
            this.id = id;
        }

        public String id() {
            return this.id;
        }
    }

    /** YACL handler that loads and saves the config file. */
    public static final ConfigClassHandler<BerliozConfig> HANDLER =
            ConfigClassHandler.createBuilder(BerliozConfig.class)
                    .id(Identifier.fromNamespaceAndPath("berlioz", "config"))
                    .serializer(handler -> GsonConfigSerializerBuilder.create(handler)
                            .setPath(FabricLoader.getInstance().getConfigDir()
                                    .resolve("berlioz").resolve("config.json"))
                            .build())
                    .build();

    /** Returns the loaded config instance. */
    public static BerliozConfig get() {
        return HANDLER.instance();
    }

    /** Returns the selected typeface, falling back to {@link Typeface#INTER} when the field is null. */
    public Typeface typeface() {
        return this.typeface != null ? this.typeface : Typeface.INTER;
    }

    // General
    /** Master music volume, 0..1. */
    @SerialEntry public float volGlobal = 1.0f;
    /** Volume of ambient zone tracks, 0..1. */
    @SerialEntry public float volAmbient = 0.3f;
    /** Volume of DJ broadcasts, 0..1. */
    @SerialEntry public float volDj = 0.6f;
    /** Volume of server-driven tracks, 0..1. */
    @SerialEntry public float volServer = 1.0f;
    // @SerialEntry public float volSound = 1.0f;
    /** Whether Minecraft's own music is stopped while Berlioz music is active. */
    @SerialEntry public boolean coverMcSounds = true;
    /** Default fade in/out duration in seconds, used when a message carries no fade. */
    @SerialEntry public float fade = 2.5f;
    @SerialEntry public Typeface typeface = Typeface.INTER;
    /** Whether the legacy icon sprites are used where available. */
    @SerialEntry public boolean legacyIcons = false;

    // Player widget
    @SerialEntry public DisplayMode show = DisplayMode.CHAT;
    /** Whether the widget is hidden when no Berlioz music is active. */
    @SerialEntry public boolean hideWhenIdle = true;
    @SerialEntry public Corner position = Corner.TOP_RIGHT;
    @SerialEntry public Style style = Style.COMPLETE;

    // Streaming sources
    @SerialEntry public boolean allowYoutube = true;
    @SerialEntry public boolean allowSoundcloud = true;
    @SerialEntry public boolean allowRaw = true;

    // Server trust
    /** Policy applied to servers present in neither list below. */
    @SerialEntry public ServerTrust defaultServerTrust = ServerTrust.ASK;
    /** Server keys always allowed; checked after {@link #blockedServers}. */
    @SerialEntry public List<String> trustedServers = new ArrayList<>();
    /** Server keys always blocked; takes precedence over {@link #trustedServers}. */
    @SerialEntry public List<String> blockedServers = new ArrayList<>();
}
