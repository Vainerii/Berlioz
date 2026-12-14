package vai.berlioz.client.network;

import com.mojang.brigadier.CommandDispatcher;
import java.net.URI;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.command.v2.ClientCommandRegistrationCallback;
import net.fabricmc.fabric.api.client.command.v2.ClientCommands;
import net.fabricmc.fabric.api.client.command.v2.FabricClientCommandSource;
import net.minecraft.ChatFormatting;
import net.minecraft.client.Minecraft;
import net.minecraft.client.multiplayer.ServerData;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.network.chat.ClickEvent;
import net.minecraft.network.chat.Component;
import net.minecraft.network.chat.HoverEvent;
import vai.berlioz.client.config.BerliozConfig;
import vai.berlioz.client.music.loader.ExternalMusicManager;

/**
 * Decides whether the current server may impose track fetches on this client (PLAY_ORDER, CACHE_ORDER),
 * since those make the client download arbitrary URLs.
 *
 * <p>Servers are identified by their address ({@code ServerData.ip}). The decision combines the persistent
 * lists in {@link BerliozConfig} (blocked wins over trusted), the per-session allow set, and the configured
 * default policy. In {@code ASK} mode a chat prompt with clickable {@code /berlioztrust} actions is shown
 * once per session and the fetch is refused until the player answers.
 */
public final class ServerTrustManager {

    /** Server keys allowed for this session only; cleared by {@link #resetSession()}. */
    private static final Set<String> sessionAllowed = ConcurrentHashMap.newKeySet();
    /** Server keys already shown the trust prompt this session. */
    private static final Set<String> prompted = ConcurrentHashMap.newKeySet();
    /** Url of the last "blocked track" chat notice, to avoid repeating it; null if none. */
    private static volatile String lastBlockedNotice = null;

    private ServerTrustManager() {}

    /** Registers the client command {@code /berlioztrust <allow|always|block>} used by the chat prompt. */
    public static void register() {
        ClientCommandRegistrationCallback.EVENT.register((dispatcher, _) -> registerCommand(dispatcher));
    }

    /** Builds the {@code /berlioztrust} command tree: {@code allow} (session), {@code always} and {@code block}. */
    private static void registerCommand(CommandDispatcher<FabricClientCommandSource> dispatcher) {
        dispatcher.register(ClientCommands.literal("berlioztrust")
                .then(ClientCommands.literal("allow").executes(_ -> {
                    allowSession();
                    return 1;
                }))
                .then(ClientCommands.literal("always").executes(_ -> {
                    allowAlways();
                    return 1;
                }))
                .then(ClientCommands.literal("block").executes(_ -> {
                    block();
                    return 1;
                })));
    }

    /** Forgets session-only allowances, prompts and notices; called when joining a server. */
    public static void resetSession() {
        sessionAllowed.clear();
        prompted.clear();
        lastBlockedNotice = null;
    }

    /**
     * Returns whether the current server may make the client fetch a URL.
     *
     * <p>Always true when there is no current server entry (e.g. singleplayer). Side effect: in {@code ASK}
     * mode, shows the trust prompt once per server and returns false.
     */
    public static boolean allowsImposedFetch() {
        String key = currentKey();
        if (key == null) return true;
        BerliozConfig cfg = BerliozConfig.get();
        if (cfg.blockedServers.contains(key)) return false;
        if (cfg.trustedServers.contains(key) || sessionAllowed.contains(key)) return true;
        return switch (cfg.defaultServerTrust) {
            case ALLOW -> true;
            case BLOCK -> false;
            case ASK -> {
                promptOnce(key);
                yield false;
            }
        };
    }

    /**
     * Returns whether the current server is explicitly refused: blocked, or untrusted under the BLOCK
     * default. Unlike {@link #allowsImposedFetch()}, never prompts and treats ASK as not blocked.
     */
    private static boolean isBlocked() {
        String key = currentKey();
        if (key == null) return false;
        BerliozConfig cfg = BerliozConfig.get();
        if (cfg.blockedServers.contains(key)) return true;
        if (cfg.trustedServers.contains(key) || sessionAllowed.contains(key)) return false;
        return cfg.defaultServerTrust == BerliozConfig.ServerTrust.BLOCK;
    }

    /**
     * Tells the player in chat that a track from a blocked server was ignored, with a link to listen to it
     * in a browser (only for http/https urls) and a hint on how to change the setting.
     *
     * <p>Skipped for empty urls, servers not blocked, a repeat of the previous url, or when no player exists.
     */
    public static void notifyBlockedTrack(String url) {
        if (url.isEmpty() || !isBlocked()) return;
        if (url.equals(lastBlockedNotice)) return;
        lastBlockedNotice = url;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        URI httpUri = httpUri(url);
        Component link = Component.translatable("berlioz.trust.blocked.listen").withStyle(style -> {
            style = style.withColor(ChatFormatting.WHITE).withUnderlined(true)
                    .withHoverEvent(new HoverEvent.ShowText(Component.literal(url)));
            return httpUri != null ? style.withClickEvent(new ClickEvent.OpenUrl(httpUri)) : style;
        });
        Component help = Component.translatable("berlioz.trust.blocked.help").withStyle(style -> style
                .withColor(ChatFormatting.YELLOW)
                .withHoverEvent(new HoverEvent.ShowText(
                        Component.translatable("berlioz.trust.blocked.helpHover"))));
        Component message = Component.translatable("berlioz.trust.blocked.line", link)
                .withStyle(ChatFormatting.AQUA)
                .append(Component.literal(" "))
                .append(help);
        player.sendSystemMessage(message);
    }

    /** Parses {@code url} and returns it only if it is a valid http(s) URI, else null. */
    private static URI httpUri(String url) {
        try {
            URI uri = URI.create(url);
            String scheme = uri.getScheme();
            if (scheme != null && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"))) {
                return uri;
            }
        } catch (IllegalArgumentException ignored) { }
        return null;
    }

    /** Returns the current server's address used as trust key, or null when not on a multiplayer server. */
    private static String currentKey() {
        ServerData server = Minecraft.getInstance().getCurrentServer();
        return server != null ? server.ip : null;
    }

    /** Sends the allow / always / block chat prompt, at most once per server key per session. */
    private static void promptOnce(String key) {
        if (!prompted.add(key)) return;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) return;
        Component message = Component.translatable("berlioz.trust.prompt")
                .append(Component.literal(" "))
                .append(action("berlioz.trust.allow", "/berlioztrust allow", ChatFormatting.GREEN))
                .append(Component.literal(" "))
                .append(action("berlioz.trust.always", "/berlioztrust always", ChatFormatting.AQUA))
                .append(Component.literal(" "))
                .append(action("berlioz.trust.block", "/berlioztrust block", ChatFormatting.RED));
        player.sendSystemMessage(message);
    }

    /** Builds an underlined, colored chat label that runs {@code command} when clicked. */
    private static Component action(String labelKey, String command, ChatFormatting color) {
        return Component.translatable(labelKey).withStyle(style -> style
                .withColor(color)
                .withUnderlined(true)
                .withClickEvent(new ClickEvent.RunCommand(command)));
    }

    /** {@code /berlioztrust allow}: trusts the current server for this session, then asks for the next track. */
    private static void allowSession() {
        String key = currentKey();
        if (key == null) return;
        sessionAllowed.add(key);
        notifyPlayer("berlioz.trust.allowed");
        BerliozClientNetwork.askNext();
    }

    /** {@code /berlioztrust always}: persistently trusts the current server (saves config), then asks for next track. */
    private static void allowAlways() {
        String key = currentKey();
        if (key == null) return;
        BerliozConfig cfg = BerliozConfig.get();
        cfg.blockedServers.remove(key);
        if (!cfg.trustedServers.contains(key)) cfg.trustedServers.add(key);
        sessionAllowed.add(key);
        BerliozConfig.HANDLER.save();
        notifyPlayer("berlioz.trust.alwaysAllowed");
        BerliozClientNetwork.askNext();
    }

    /** {@code /berlioztrust block}: persistently blocks the current server (saves config) and fades out playback. */
    private static void block() {
        String key = currentKey();
        if (key == null) return;
        BerliozConfig cfg = BerliozConfig.get();
        cfg.trustedServers.remove(key);
        sessionAllowed.remove(key);
        if (!cfg.blockedServers.contains(key)) cfg.blockedServers.add(key);
        BerliozConfig.HANDLER.save();
        ExternalMusicManager.getInstance().fadeOutAndStop();
        notifyPlayer("berlioz.trust.blocked");
    }

    /** Sends the translatable {@code key} to the local player's chat, if a player exists. */
    private static void notifyPlayer(String key) {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            player.sendSystemMessage(Component.translatable(key));
        }
    }
}
