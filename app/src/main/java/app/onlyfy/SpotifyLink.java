package app.onlyfy;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.Locale;
import java.util.Arrays;
import java.util.List;

/** Translate only supported Spotify links into HTTPS web-player navigation. */
final class SpotifyLink {
    private static final List<String> WEB_HOSTS = Arrays.asList("open.spotify.com", "spotify.link", "spotify.app.link");
    private static final List<String> CONTENT_TYPES = Arrays.asList(
        "track", "album", "artist", "playlist", "show", "episode", "user", "audiobook", "chapter");

    static boolean isShortHost(String host) {
        return "spotify.link".equals(host) || "spotify.app.link".equals(host);
    }

    static String webUrl(String value) {
        if (value == null || value.length() > 8192) return null;
        final URI uri;
        try { uri = new URI(value); }
        catch (URISyntaxException invalid) { return null; }
        String scheme = uri.getScheme();
        if (scheme == null) return null;
        scheme = scheme.toLowerCase(Locale.ROOT);
        if ("spotify".equals(scheme)) {
            if (!uri.isOpaque() || uri.getRawFragment() != null) return null;
            String[] parts = uri.getRawSchemeSpecificPart().split(":", -1);
            if (parts.length == 2 && CONTENT_TYPES.contains(parts[0]) && validId(parts[1])) {
                return "https://open.spotify.com/" + parts[0] + "/" + parts[1];
            }
            if (parts.length == 4 && "user".equals(parts[0]) && validId(parts[1])
                    && "playlist".equals(parts[2]) && validId(parts[3])) {
                return "https://open.spotify.com/playlist/" + parts[3];
            }
            return null;
        }
        if (!"https".equals(scheme) && !"http".equals(scheme)) return null;
        String host = uri.getHost();
        if (host == null || !WEB_HOSTS.contains(host.toLowerCase(Locale.ROOT))
                || uri.getRawUserInfo() != null || uri.getPort() != -1) return null;
        // Preserve locale paths, invite links and query parameters; never load HTTP or arbitrary hosts.
        return "https://" + host.toLowerCase(Locale.ROOT)
            + (uri.getRawPath() == null ? "" : uri.getRawPath())
            + (uri.getRawQuery() == null ? "" : "?" + uri.getRawQuery())
            + (uri.getRawFragment() == null ? "" : "#" + uri.getRawFragment());
    }

    /** The place inside Spotify's page that a link leads to, or null when the page has to load for it. */
    static String pagePath(String webUrl) {
        if (webUrl == null) return null;
        java.util.regex.Matcher link = PAGE.matcher(webUrl);
        return link.matches() && CONTENT_TYPES.contains(link.group(2)) && validId(link.group(3)) ?
            link.group(1) + (link.group(4) == null ? "" : link.group(4)) : null;
    }
    // Without the language that a shared link can begin with, and without what follows a #.
    private static final java.util.regex.Pattern PAGE = java.util.regex.Pattern.compile(
        "https://open\\.spotify\\.com(?:/intl-[A-Za-z-]+)?(/([a-z]+)/([^/?#]+))/?(\\?[^#]*)?(?:#.*)?");

    private static boolean validId(String value) {
        return value.matches("[A-Za-z0-9._-]{1,128}") && !".".equals(value) && !"..".equals(value);
    }

    private SpotifyLink() {}

    /** Google ends a sign-in on the address of the person's own country, such as accounts.google.co.uk. */
    static boolean isGoogleSignIn(String host) {
        return host != null && (host.matches("accounts\\.google\\.(com|[a-z]{2}|com?\\.[a-z]{2})") ||
            host.equals("accounts.youtube.com") || host.equals("myaccount.google.com") ||
            host.equals("consent.google.com") || host.equals("gds.google.com"));
    }
}
