package app.onlyfy;

import android.content.Context;
import android.content.SharedPreferences;
import android.media.browse.MediaBrowser;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

/** The playlists, albums and artists that Home and the Library showed last, for "For you" in Android Auto. */
final class CarForYou {
    private static final int MAX_ROWS = 10, ENOUGH = 4;
    private static final String COVER = "https://i.scdn.co/image/ab67706f00000002";
    /** Lists everybody has, until Home or the Library was read once. */
    private static final String[][] STARTERS = {
        {"/collection/tracks", "Liked Songs", "https://misc.scdn.co/liked-songs/liked-songs-300.png"},
        {"/playlist/37i9dQZF1DXcBWIGoYBM5M", "Today\u2019s Top Hits", COVER + "cfa356453951f3504f0e4f41"},
        {"/playlist/37i9dQZF1DX4JAvHpjipBk", "New Music Friday", COVER + "40afef5892fb1c00bcc58992"},
        {"/playlist/37i9dQZF1DX4WYpdgoIcn6", "Chill Hits", COVER + "0408713c731caaf1f800615a"},
        {"/playlist/37i9dQZF1DX0XUsuxWHRQd", "RapCaviar", COVER + "86f86265bd52c98d3a266724"},
        {"/playlist/37i9dQZF1DWXRqgorJj26U", "Rock Classics", COVER + "694bf33281695f3b7542a09a"},
        {"/playlist/37i9dQZF1DX10zKzsJ2jva", "Viva Latino", COVER + "8fc14985ed6c6f7c3c88b6de"},
        {"/playlist/37i9dQZF1DX4dyzvuaRJ0n", "mint", COVER + "5c77a3461f38910cb095d1d7"}};
    private CarForYou() {}

    private static SharedPreferences prefs(Context context) {
        return context.getSharedPreferences("car-for-you", Context.MODE_PRIVATE);
    }

    /** Lists only: a song needs the page it is on. Library rows without a link are only known until the app closes. */
    private static boolean usable(JSONObject row) {
        String path = list(row);
        return CarBrowseBridge.isSongList(path) && !path.startsWith("/onlyfy-local/") && !row.optBoolean("playAll")
            && !row.optString("title").trim().isEmpty();
    }

    /** The list itself, also for a row that only has a name of its own on that page. */
    private static String list(JSONObject row) {
        String path = row.optString("path"), known = row.optString("resolvedRoute");
        return path.startsWith("/onlyfy-local/") && !known.isEmpty() ? known : path;
    }

    private static boolean hasCover(JSONObject row) {
        return row != null && usable(row) && !row.optString("artwork").isEmpty();
    }

    /** True when something changed. */
    static boolean save(Context context, String page, JSONArray rows) {
        if (rows == null || !"home".equals(page) && !"library".equals(page)) return false;
        JSONArray kept = new JSONArray();
        Set<String> seen = new HashSet<>();
        int covers = 0;
        for (int i = 0; i < rows.length(); i++) if (hasCover(rows.optJSONObject(i))) covers++;
        for (int i = 0; i < rows.length() && kept.length() < MAX_ROWS; i++) {
            JSONObject row = rows.optJSONObject(i);
            // A row whose cover has not loaded yet looks empty beside the others.
            if (row == null || !usable(row) || covers >= 4 && !hasCover(row) || !seen.add(list(row))) continue;
            try {
                kept.put(new JSONObject().put("path", list(row)).put("title", row.optString("title"))
                    .put("subtitle", row.optString("subtitle")).put("artwork", row.optString("artwork")));
            } catch (JSONException impossible) { return false; }
        }
        if (kept.length() == 0 || kept.toString().equals(prefs(context).getString(page, ""))) return false;
        prefs(context).edit().putString(page, kept.toString()).apply();
        return true;
    }

    /** Whether Home or the Library was read already. */
    static boolean saved(Context context) { return count(context) > 0; }
    static int count(Context context) { return own(context, new HashSet<>()).size(); }

    /** Home as it was read last, to open and not to play. Empty before the first time. */
    static List<MediaBrowser.MediaItem> lastHome(Context context) {
        try {
            return CarBrowseBridge.items(new JSONObject().put("items", new JSONArray(prefs(context).getString("home", "[]"))));
        } catch (JSONException broken) { return new ArrayList<>(); }
    }

    /** Never empty: the user's own lists, with playlists of Spotify behind them while there are only a few. */
    static List<MediaBrowser.MediaItem> rows(Context context) {
        Set<String> seen = new HashSet<>();
        List<MediaBrowser.MediaItem> result = own(context, seen);
        if (result.size() >= ENOUGH) return result;
        for (String[] list : STARTERS) {
            if (result.size() >= MAX_ROWS || !seen.add(list[0])) continue;
            try {
                result.add(CarBrowseBridge.playableList(new JSONObject().put("path", list[0])
                    .put("title", list[0].startsWith("/collection/") ? Texts.t("Liked Songs") : list[1]).put("artwork", list[2])));
            } catch (JSONException impossible) { throw new IllegalStateException(impossible); }
        }
        return result;
    }

    /** Home first, filled up from the Library. */
    private static List<MediaBrowser.MediaItem> own(Context context, Set<String> seen) {
        List<MediaBrowser.MediaItem> result = new ArrayList<>();
        for (String page : new String[]{"home", "library"}) {
            JSONArray rows;
            try { rows = new JSONArray(prefs(context).getString(page, "[]")); } catch (JSONException broken) { continue; }
            for (int i = 0; i < rows.length() && result.size() < MAX_ROWS; i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null && usable(row) && seen.add(row.optString("path"))) result.add(CarBrowseBridge.playableList(row));
            }
        }
        return result;
    }

    /** Someone signs in or out: the lists can be of another account. */
    static void clear(Context context) {
        if (!prefs(context).getAll().isEmpty()) prefs(context).edit().clear().apply();
    }
}
