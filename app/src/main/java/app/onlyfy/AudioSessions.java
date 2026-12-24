package app.onlyfy;

import android.os.Handler;
import android.os.Looper;

/** The audio sessions of the web player's own sound, so that the equalizer changes nothing else. */
final class AudioSessions {
    private static final Handler ui = new Handler(Looper.getMainLooper());
    private static boolean loaded, watching, seen;
    private static Runnable listener;

    private AudioSessions() {}

    /** Has to come after GeckoView's library is loaded and before its first sound. Calling it again does nothing. */
    static void start(Runnable onChange) {
        listener = onChange;
        if (watching) return;
        try {
            if (!loaded) { System.loadLibrary("onlyfyaudio"); loaded = true; }
            watching = watch();
            android.util.Log.i("OnlyFy", "Own sound found: " + watching);
        } catch (LinkageError error) {
            android.util.Log.w("OnlyFy", "Own sound not found", error);
        }
    }

    /** Whether the web player's next sounds are followed. */
    static boolean watching() { return watching; }

    static int[] open() {
        int[] open = loaded ? sessions() : new int[0];
        if (open.length > 0) seen = true;
        return open;
    }

    /** False on phones where the web player's sound does not show its session. */
    static boolean known() { return seen; }

    /** From GeckoView's sound thread. */
    static void changed() { ui.post(() -> { if (listener != null) listener.run(); }); }

    private static native boolean watch();
    private static native int[] sessions();
}
