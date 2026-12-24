package app.onlyfy;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/** Bass, treble and presets for what the phone plays. The web player's own sound session is out of
 * reach, so this is Android's equalizer for all sound, held only while music plays in OnlyFy. */
final class Equalizer {
    static final String[] PRESETS = {"Normal", "Rock", "Pop", "Vocal", "Dance", "Classical"};
    static final int MOST = 10; // dB, for bass and treble
    /** Songs follow each other with short silences. */
    private static final long RELEASE_MS = 3_000L;
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable release = this::release;
    private android.media.audiofx.Equalizer effect;
    private boolean on, failed, releasing;
    private int preset, bass, treble;

    Equalizer(FyApp app) {
        this.app = app;
        SharedPreferences saved = saved();
        on = saved.getBoolean("equalizer", false);
        preset = Math.max(0, java.util.Arrays.asList(PRESETS).indexOf(saved.getString("equalizer_preset", PRESETS[0])));
        bass = saved.getInt("equalizer_bass", 0);
        treble = saved.getInt("equalizer_treble", 0);
    }

    private SharedPreferences saved() { return app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE); }

    boolean on() { return on; }
    int preset() { return preset; }
    int bass() { return bass; }
    int treble() { return treble; }
    boolean active() { return effect != null; }

    /** False when this phone does not allow it; it then stays off. */
    boolean turn(boolean wanted) {
        if (wanted && !available()) return false;
        on = wanted;
        saved().edit().putBoolean("equalizer", on).apply();
        update();
        return true;
    }

    void choose(int chosen) { preset = chosen; saved().edit().putString("equalizer_preset", PRESETS[chosen]).apply(); shape(); }
    void setBass(int decibels) { bass = decibels; saved().edit().putInt("equalizer_bass", bass).apply(); shape(); }
    void setTreble(int decibels) { treble = decibels; saved().edit().putInt("equalizer_treble", treble).apply(); shape(); }

    /** Called on every playback change. */
    void update() {
        if (on && app.playing && !app.closing) {
            if (releasing) { releasing = false; ui.removeCallbacks(release); }
            if (effect == null && !failed) hold();
        } else if (effect != null) {
            if (!on || app.closing) release();
            else if (!releasing) { releasing = true; ui.postDelayed(release, RELEASE_MS); }
        }
    }

    private boolean available() {
        failed = false;
        if (effect != null) return true;
        hold();
        boolean works = effect != null;
        if (!app.playing) release();
        return works;
    }

    private void hold() {
        try {
            effect = new android.media.audiofx.Equalizer(0, 0);
            shape();
            if (effect != null && effect.setEnabled(true) != android.media.audiofx.AudioEffect.SUCCESS) fail(null);
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            fail(error);
        }
    }

    private void fail(Throwable error) {
        android.util.Log.w("OnlyFy", "Equalizer unavailable", error);
        release();
        failed = true;
    }

    private void release() {
        ui.removeCallbacks(release);
        releasing = false;
        if (effect == null) return;
        android.media.audiofx.Equalizer old = effect;
        effect = null;
        try { old.release(); } catch (RuntimeException ignored) { /* Android already let it go. */ }
    }

    private void shape() {
        if (effect == null) return;
        try {
            short[] range = effect.getBandLevelRange();
            for (short band = 0; band < effect.getNumberOfBands(); band++) {
                double level = EqualizerCurve.level(preset, bass, treble, effect.getCenterFreq(band) / 1000.0) * 100;
                effect.setBandLevel(band, (short)Math.max(range[0], Math.min(range[1], Math.round(level))));
            }
        } catch (RuntimeException error) {
            fail(error);
        }
    }
}
