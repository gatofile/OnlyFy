package app.onlyfy;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/** Ten bars and presets for what the phone plays. The web player's own sound session is out of
 * reach, so this is Android's equalizer for all sound, held only while music plays in OnlyFy. */
final class Equalizer {
    static final String[] PRESETS = {"Normal", "Rock", "Pop", "Vocal", "Dance", "Classical", "Custom"};
    static final int CUSTOM = PRESETS.length - 1;
    static final int MOST = 12; // dB, for each bar
    /** Songs follow each other with short silences. */
    private static final long RELEASE_MS = 3_000L;
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable release = this::release;
    // Android 9 and later: exactly the ten bars. Before that, the few bands that the phone has.
    private android.media.audiofx.AudioEffect effect;
    private boolean on, failed, releasing, simple;
    private int preset;
    private int[] own;

    Equalizer(FyApp app) {
        this.app = app;
        SharedPreferences saved = saved();
        on = saved.getBoolean("equalizer", false);
        preset = Math.max(0, java.util.Arrays.asList(PRESETS).indexOf(saved.getString("equalizer_preset", PRESETS[0])));
        own = EqualizerCurve.parse(saved.getString("equalizer_bars", null), MOST);
        if (own == null) own = fromBassAndTreble(saved.getInt("equalizer_bass", 0), saved.getInt("equalizer_treble", 0));
    }

    private SharedPreferences saved() { return app.getSharedPreferences("onlyfy", android.content.Context.MODE_PRIVATE); }

    boolean on() { return on; }
    int preset() { return preset; }
    int[] bars() { return preset == CUSTOM ? own.clone() : EqualizerCurve.preset(preset); }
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
    /** Moving a bar of a preset makes it the user's own. */
    void setBar(int bar, int decibels) {
        own = bars();
        own[bar] = decibels;
        preset = CUSTOM;
        saved().edit().putString("equalizer_preset", PRESETS[CUSTOM]).putString("equalizer_bars", EqualizerCurve.text(own)).apply();
        shape();
    }

    /** 1.6.20261224.000b had two sliders on top of the preset. */
    private int[] fromBassAndTreble(int bass, int treble) {
        int[] bars = bars(preset);
        if (bass == 0 && treble == 0) return bars;
        for (int i = 0; i < bars.length; i++)
            bars[i] = Math.max(-MOST, Math.min(MOST, bars[i] + (i < 3 ? bass : i == 3 ? bass / 2 : i > 7 ? treble : i == 7 ? treble / 2 : 0)));
        preset = CUSTOM;
        saved().edit().putString("equalizer_preset", PRESETS[CUSTOM]).putString("equalizer_bars", EqualizerCurve.text(bars))
            .remove("equalizer_bass").remove("equalizer_treble").apply();
        return bars;
    }
    private static int[] bars(int preset) { return EqualizerCurve.preset(preset == CUSTOM ? 0 : preset); }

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
            if (android.os.Build.VERSION.SDK_INT >= 28 && !simple) effect = tenBars();
            if (effect == null) effect = new android.media.audiofx.Equalizer(0, 0);
            shape();
            if (effect != null && effect.setEnabled(true) != android.media.audiofx.AudioEffect.SUCCESS) fail(null);
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            fail(error);
        }
    }

    /** Null where the phone lacks this effect. */
    @android.annotation.TargetApi(28)
    private static android.media.audiofx.AudioEffect tenBars() {
        try {
            var settings = new android.media.audiofx.DynamicsProcessing.Config.Builder(
                android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, EqualizerCurve.TONES.length, false, 0, false, 0, true)
                // Long enough to tell the deepest bars apart.
                .setPreferredFrameDuration(40);
            // Raised bars must not distort loud songs.
            settings.setLimiterAllChannelsTo(new android.media.audiofx.DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, -1, 0));
            return new android.media.audiofx.DynamicsProcessing(0, 0, settings.build());
        } catch (RuntimeException error) {
            android.util.Log.w("OnlyFy", "No ten-bar equalizer", error);
            return null;
        }
    }

    @android.annotation.TargetApi(28)
    private static void shape(android.media.audiofx.DynamicsProcessing effect, int[] bars) {
        var equalizer = new android.media.audiofx.DynamicsProcessing.Eq(true, true, bars.length);
        int highest = 0;
        for (int i = 0; i < bars.length; i++) {
            highest = Math.max(highest, bars[i]);
            // Each bar reaches halfway to the next one.
            float end = i == bars.length - 1 ? 20_000 : (float)Math.sqrt((double)EqualizerCurve.TONES[i] * EqualizerCurve.TONES[i + 1]);
            equalizer.setBand(i, new android.media.audiofx.DynamicsProcessing.EqBand(true, end, bars[i]));
        }
        effect.setPreEqAllChannelsTo(equalizer);
        effect.setInputGainAllChannelsTo(-highest / 2f);
    }

    private void fail(Throwable error) {
        android.util.Log.w("OnlyFy", "Equalizer unavailable", error);
        boolean again = effect != null && !(effect instanceof android.media.audiofx.Equalizer);
        release();
        if (again) {
            // This phone has the ten bars in name only.
            simple = true;
            hold();
        } else failed = true;
    }

    private void release() {
        ui.removeCallbacks(release);
        releasing = false;
        if (effect == null) return;
        android.media.audiofx.AudioEffect old = effect;
        effect = null;
        try { old.release(); } catch (RuntimeException ignored) { /* Android already let it go. */ }
    }

    private void shape() {
        if (effect == null) return;
        try {
            int[] bars = bars();
            if (!(effect instanceof android.media.audiofx.Equalizer)) {
                shape((android.media.audiofx.DynamicsProcessing)effect, bars);
                return;
            }
            android.media.audiofx.Equalizer phone = (android.media.audiofx.Equalizer)effect;
            short[] range = phone.getBandLevelRange();
            for (short band = 0; band < phone.getNumberOfBands(); band++) {
                double level = EqualizerCurve.level(bars, phone.getCenterFreq(band) / 1000.0) * 100;
                phone.setBandLevel(band, (short)Math.max(range[0], Math.min(range[1], Math.round(level))));
            }
        } catch (RuntimeException error) {
            fail(error);
        }
    }
}
