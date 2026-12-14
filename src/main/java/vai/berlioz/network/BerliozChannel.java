package vai.berlioz.network;

import net.minecraft.resources.Identifier;

/** Identifiers of the plugin-message channel ({@code berlioz:main}) shared by client and server. */
public final class BerliozChannel {
    public static final String NAMESPACE = "berlioz";
    public static final String NAME = "main";
    public static final Identifier ID = Identifier.fromNamespaceAndPath(NAMESPACE, NAME);
    /** Channel id as a string, {@code namespace:name}. */
    public static final String KEY = NAMESPACE + ":" + NAME;

    private BerliozChannel() {}
}
