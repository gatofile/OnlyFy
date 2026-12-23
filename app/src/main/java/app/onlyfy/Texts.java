package app.onlyfy;

import android.content.Context;
import android.content.SharedPreferences;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Iterator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.json.JSONException;
import org.json.JSONObject;

/** What OnlyFy says, in the language of Spotify or the one chosen in the settings. The code holds the English. */
final class Texts {
    static final String SAME_AS_SPOTIFY = "spotify";
    static final List<String> CODES = List.of("en", "es", "pt", "fr", "de", "it");
    /** Every language under its own name, so that it can always be found again. */
    static final List<String> NAMES = List.of("English", "Español", "Português", "Français", "Deutsch", "Italiano");
    private static volatile String code = "en";
    private static volatile Map<String, String> texts = Map.of();
    private static volatile JSONObject page = new JSONObject();

    private Texts() {}

    static String t(String english) {
        return english == null ? null : texts.getOrDefault(english, english);
    }

    static CharSequence t(CharSequence english) {
        return english instanceof String ? t((String)english) : english;
    }

    static String t(String english, Object... parts) {
        return String.format(locale(), t(english), parts);
    }

    /** The texts that OnlyFy adds to Spotify's page; empty in English. */
    static JSONObject page() { return page; }

    static String code() { return code; }

    static Locale locale() {
        return "en".equals(code) || code.equals(Locale.getDefault().getLanguage()) ? Locale.getDefault() : Locale.forLanguageTag(code);
    }

    private static SharedPreferences saved(Context context) {
        return context.getSharedPreferences("onlyfy", Context.MODE_PRIVATE);
    }

    static String chosen(Context context) {
        return saved(context).getString("language", SAME_AS_SPOTIFY);
    }

    /** Each of these answers whether the language on screen changed. */
    static boolean choose(Context context, String language) {
        saved(context).edit().putString("language", language).apply();
        return load(context);
    }

    static boolean spotifyUses(Context context, String language) {
        if (!language.matches("[A-Za-z]{2,3}(?:[-_][A-Za-z0-9]{2,8})*") || language.equals(saved(context).getString("spotify_language", null))) return false;
        saved(context).edit().putString("spotify_language", language).apply();
        return load(context);
    }

    static boolean load(Context context) {
        String wanted = chosen(context);
        // Until Spotify's page has opened once, the phone's language is the best guess.
        if (SAME_AS_SPOTIFY.equals(wanted)) wanted = saved(context).getString("spotify_language", Locale.getDefault().getLanguage());
        wanted = wanted.split("[-_]")[0].toLowerCase(Locale.ROOT);
        if (!CODES.contains(wanted)) wanted = "en";
        if (wanted.equals(code)) return false;
        Map<String, String> app = new HashMap<>();
        JSONObject forPage = new JSONObject();
        if (!"en".equals(wanted)) try {
            JSONObject all = new JSONObject(read(context));
            int index = CODES.indexOf(wanted) - 1;
            for (String part : Arrays.asList("app", "page")) {
                JSONObject entries = all.getJSONObject(part);
                for (Iterator<String> names = entries.keys(); names.hasNext();) {
                    String english = names.next(), translated = entries.getJSONArray(english).getString(index);
                    app.put(english, translated);
                    if ("page".equals(part)) forPage.put(english, translated);
                }
            }
        } catch (IOException | JSONException error) {
            android.util.Log.w("OnlyFy", "Cannot read the translations", error);
            return false;
        }
        code = wanted;
        texts = app;
        page = forPage;
        return true;
    }

    private static String read(Context context) throws IOException {
        try (InputStream input = context.getAssets().open("languages.json"); ByteArrayOutputStream bytes = new ByteArrayOutputStream()) {
            byte[] buffer = new byte[8192];
            for (int count; (count = input.read(buffer)) != -1;) bytes.write(buffer, 0, count);
            return bytes.toString("UTF-8");
        }
    }
}
