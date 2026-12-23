package app.onlyfy;

import org.json.JSONArray;
import org.json.JSONObject;
import java.util.ArrayList;
import java.util.List;

/** What a published version added, as written on its GitHub release. */
record ReleaseNotes(String version, boolean beta, String date, String text) {
    static List<ReleaseNotes> parse(String response) throws org.json.JSONException {
        JSONArray releases = new JSONArray(response);
        List<ReleaseNotes> found = new ArrayList<>();
        for (int i=0; i<releases.length(); i++) {
            JSONObject release=releases.optJSONObject(i);
            if (release==null || release.optBoolean("draft",true)) continue;
            String tag=release.optString("tag_name");
            if (!tag.startsWith("v") || !UpdateInfo.validVersionName(tag.substring(1))) continue;
            String text=release.isNull("body") ? "" : release.optString("body").replace("\r\n","\n").trim();
            String published=release.optString("published_at");
            found.add(new ReleaseNotes(tag.substring(1),release.optBoolean("prerelease"),
                published.matches("\\d{4}-\\d{2}-\\d{2}T.*") ? published.substring(0,10) : "",
                text.isEmpty() ? "No notes for this version." : text));
        }
        return found;
    }

    /** Betas are only listed for someone who asked for betas. */
    static List<ReleaseNotes> shown(List<ReleaseNotes> all, boolean betas) {
        List<ReleaseNotes> shown=new ArrayList<>();
        for (ReleaseNotes release:all) if (betas || !release.beta()) shown.add(release);
        return shown;
    }
}
