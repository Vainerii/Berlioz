package vai.berlioz.client.music.loader;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;

/** Classifies a URL by provider, which selects the player used to stream it. */
public enum MusicOrigin {
    /** youtube.com, its subdomains, and youtu.be. */
    YOUTUBE,
    /** soundcloud.com and its subdomains. */
    SOUNDCLOUD,
    /** Any other URL, treated as a direct audio stream. */
    DIRECT;

    /** Returns the origin of {@code url}; falls back to {@link #DIRECT} on unknown or unparsable hosts. */
    public static MusicOrigin of(String url) {
        String host = hostOf(url);
        if (host != null) {
            if (host.equals("youtube.com") || host.endsWith(".youtube.com") || host.equals("youtu.be")) {
                return YOUTUBE;
            }
            if (host.equals("soundcloud.com") || host.endsWith(".soundcloud.com")) {
                return SOUNDCLOUD;
            }
        }
        return DIRECT;
    }

    /** Returns whether {@code url} parses as a URI with an http or https scheme. */
    public static boolean isHttp(String url) {
        try {
            String scheme = new URI(url).getScheme();
            return scheme != null
                    && (scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https"));
        } catch (URISyntaxException e) {
            return false;
        }
    }

    private static String hostOf(String url) {
        try {
            String host = new URI(url).getHost();
            return host == null ? null : host.toLowerCase(Locale.ROOT);
        } catch (URISyntaxException e) {
            return null;
        }
    }
}
