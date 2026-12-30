package app.onlyfy;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URL;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import javax.net.ssl.HttpsURLConnection;

/** Finds where a spotify.link address leads, without loading it in the page, which would stop the music. */
final class ShortLink {
    private static final int LIMIT_MS = 4_000, LONGEST_PAGE = 64 * 1024;
    private static final Pattern IN_PAGE = Pattern.compile("https://open\\.spotify\\.com/[A-Za-z0-9/_-]+");

    /** The full link, or null when it cannot be found this way. Takes a moment, so never on the main thread. */
    static String resolve(String address) {
        try {
            for (int step = 0; step < 5; step++) {
                if (SpotifyLink.pagePath(address) != null) return address;
                URL url = new URL(address);
                if (!SpotifyLink.isShortHost(url.getHost())) return null;
                HttpsURLConnection connection = (HttpsURLConnection)url.openConnection();
                try {
                    connection.setInstanceFollowRedirects(false);
                    connection.setConnectTimeout(LIMIT_MS);
                    connection.setReadTimeout(LIMIT_MS);
                    // A phone would be sent to the app store instead.
                    connection.setRequestProperty("User-Agent", "Mozilla/5.0 (X11; Linux x86_64; rv:140.0) Gecko/20100101 Firefox/140.0");
                    int code = connection.getResponseCode();
                    if (code == 200) return firstLink(start(connection));
                    String next = connection.getHeaderField("Location");
                    if (code < 300 || code > 399 || next == null) return null;
                    address = SpotifyLink.webUrl(new URL(url, next).toString());
                } finally { connection.disconnect(); }
            }
        } catch (IOException | RuntimeException error) {
            EventLog.w("OnlyFy", "A short link was not followed: " + error.getClass().getSimpleName());
        }
        return null;
    }

    private static String firstLink(String page) {
        Matcher links = IN_PAGE.matcher(page);
        while (links.find()) if (SpotifyLink.pagePath(links.group()) != null) return links.group();
        return null;
    }

    private static String start(HttpsURLConnection connection) throws IOException {
        try (InputStream input = connection.getInputStream(); ByteArrayOutputStream page = new ByteArrayOutputStream()) {
            byte[] part = new byte[8192];
            for (int count; page.size() < LONGEST_PAGE && (count = input.read(part)) != -1;) page.write(part, 0, count);
            return page.toString("UTF-8");
        }
    }

    private ShortLink() {}
}
