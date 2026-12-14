package vai.berlioz.client.music.loader;

import java.net.URI;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Normalizes track URLs to a short canonical form so network packets stay small.
 * Only YouTube and SoundCloud links are rewritten; other URLs are returned as is.
 */
public final class UrlCleaner {
    /** Maximum URL length (in characters) accepted for a track. */
    public static final int MAX_URL_LENGTH = 256;

    private static final Pattern VIDEO_ID = Pattern.compile("[A-Za-z0-9_-]{11}");

    private UrlCleaner() {}

    /**
     * Returns a shortened URL: YouTube watch/youtu.be/shorts/live/embed links with a valid 11-character video id
     * become {@code https://www.youtube.com/watch?v=<id>} (dropping playlist and tracking parameters), and
     * SoundCloud links lose their query string. Anything else comes back stripped of surrounding whitespace.
     */
    public static String clean(String url) {
        String trimmed = url.strip();
        URI uri;
        try {
            uri = URI.create(trimmed);
        } catch (IllegalArgumentException e) {
            return trimmed;
        }
        if (uri.getHost() == null) return trimmed;
        String host = uri.getHost().toLowerCase(Locale.ROOT);
        String path = uri.getPath() == null ? "" : uri.getPath();

        String id = null;
        if (host.equals("youtu.be")) {
            id = path.length() > 1 ? path.substring(1) : null;
        } else if (host.endsWith("youtube.com")) {
            if (path.equals("/watch")) {
                id = UrlCleaner.queryParam(uri, "v");
            } else if (path.startsWith("/shorts/") || path.startsWith("/live/") || path.startsWith("/embed/")) {
                id = path.substring(path.indexOf('/', 1) + 1);
            }
        } else if (host.endsWith("soundcloud.com") && uri.getRawQuery() != null) {
            return "https://soundcloud.com" + path;
        }
        if (id != null && VIDEO_ID.matcher(id).matches()) {
            return "https://www.youtube.com/watch?v=" + id;
        }
        return trimmed;
    }

    /** Returns the raw value of a query parameter, or null if absent or without {@code =}. */
    private static String queryParam(URI uri, String name) {
        String query = uri.getRawQuery();
        if (query == null) return null;
        for (String pair : query.split("&")) {
            int eq = pair.indexOf('=');
            if (eq > 0 && pair.substring(0, eq).equals(name)) return pair.substring(eq + 1);
        }
        return null;
    }
}
