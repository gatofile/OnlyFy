package app.onlyfy;

public final class SpotifyLinkTest {
    private static void expect(String input, String expected) {
        String actual = SpotifyLink.webUrl(input);
        if (!java.util.Objects.equals(actual, expected))
            throw new AssertionError(input + " => " + actual + " (expected " + expected + ")");
    }

    public static void main(String[] args) {
        String shared = "https://open.spotify.com/intl-pt/track/4cOdK2wGLETKBW3PvgPWqT?si=abc%2Fdef#fragment";
        expect(shared, shared);
        expect("http://OPEN.SPOTIFY.COM/playlist/abc", "https://open.spotify.com/playlist/abc");
        expect("https://spotify.link/AbC?si=1", "https://spotify.link/AbC?si=1");
        expect("https://spotify.app.link/AbC", "https://spotify.app.link/AbC");
        for (String kind : new String[] {"track","album","artist","playlist","show","episode","user","audiobook","chapter"})
            expect("spotify:" + kind + ":abc123", "https://open.spotify.com/" + kind + "/abc123");
        expect("spotify:user:example:playlist:ABC123", "https://open.spotify.com/playlist/ABC123");
        for (String bad : new String[] { null, "", "https://open.spotify.com.evil.test/track/a",
                "https://open.spotify.com@evil.test/", "https://evil.test@open.spotify.com/",
                "https://open.spotify.com:8080/", "https://spotify.link.evil.test/",
                "https://accounts.spotify.com/", "javascript:alert(1)", "file:///etc/passwd",
                "spotify:track:../foo", "spotify:track:..", "spotify:track:abc?bad",
                "spotify:track:%2F", "spotify:unknown:abc", "spotify:track:abc#oops",
                "https://open.spotify.com\\@evil.test/" })
            expect(bad, null);
        for (String[] link : new String[][] {
                {shared, "/track/4cOdK2wGLETKBW3PvgPWqT?si=abc%2Fdef"},
                {"https://open.spotify.com/intl-pt-BR/album/abc", "/album/abc"},
                {"https://open.spotify.com/playlist/abc/", "/playlist/abc"},
                {"https://open.spotify.com/episode/abc?si=1&t=2", "/episode/abc?si=1&t=2"},
                {"https://open.spotify.com/", null}, {"https://open.spotify.com/unknown/abc", null},
                {"https://open.spotify.com/playlist/abc/invite", null}, {"https://open.spotify.com/track/..", null},
                {"https://open.spotify.com.evil.test/track/abc", null}, {"https://spotify.link/AbC", null}, {null, null}}) {
            String path = SpotifyLink.pagePath(link[0]);
            if (!java.util.Objects.equals(path, link[1])) throw new AssertionError(link[0] + " leads to " + path);
        }
        for (String host : new String[] {"accounts.google.com","accounts.google.pt","accounts.google.de","accounts.google.co.uk",
                "accounts.google.com.br","accounts.google.co.jp","accounts.youtube.com","myaccount.google.com","consent.google.com","gds.google.com"})
            if (!SpotifyLink.isGoogleSignIn(host)) throw new AssertionError("Google sign-in blocked: " + host);
        for (String host : new String[] {null,"","google.com","www.google.com","accounts.google","accounts.google.evil.com","accounts.google.com.evil",
                "accounts.google.com.evil.com","accounts.google.co.uk.evil.com","evilaccounts.google.com","accounts-google.com","accounts.google.org.uk","youtube.com"})
            if (SpotifyLink.isGoogleSignIn(host)) throw new AssertionError("Not a Google sign-in address: " + host);
        System.out.println("PASS: Spotify link normalization and rejection.");
    }
}
