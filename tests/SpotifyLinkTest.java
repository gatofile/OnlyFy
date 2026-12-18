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
        System.out.println("PASS: Spotify link normalization and rejection.");
    }
}
