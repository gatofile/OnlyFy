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
    private static final int MAX_ROWS = 10;
    private CarForYou() {}

    private static SharedPreferences saved(Context context) {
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
        if (kept.length() == 0 || kept.toString().equals(saved(context).getString(page, ""))) return false;
        saved(context).edit().putString(page, kept.toString()).apply();
        return true;
    }

    /** Home first, filled up from the Library. */
    static List<MediaBrowser.MediaItem> rows(Context context) {
        List<MediaBrowser.MediaItem> result = new ArrayList<>();
        Set<String> seen = new HashSet<>();
        for (String page : new String[]{"home", "library"}) {
            JSONArray rows;
            try { rows = new JSONArray(saved(context).getString(page, "[]")); } catch (JSONException broken) { continue; }
            for (int i = 0; i < rows.length() && result.size() < MAX_ROWS; i++) {
                JSONObject row = rows.optJSONObject(i);
                if (row != null && usable(row) && seen.add(row.optString("path"))) result.add(CarBrowseBridge.playableList(row));
            }
        }
        return result;
    }

    /** Someone signs in or out: the lists can be of another account. */
    static void clear(Context context) {
        if (!saved(context).getAll().isEmpty()) saved(context).edit().clear().apply();
    }
}
