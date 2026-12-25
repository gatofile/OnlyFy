package app.onlyfy;

import android.content.SharedPreferences;
import android.os.Handler;
import android.os.Looper;

/** Ten bars and presets for what OnlyFy plays, and for nothing else on the phone. */
final class Equalizer {
    static final String[] PRESETS = {
        "Normal", "Bass booster", "Extra bass", "Bass reducer", "Treble booster", "Treble reducer", "Vocal", "Loudness", "Small speakers", "Podcasts",
        "Acoustic", "Classical", "Dance", "Electronic", "Hip-hop", "Jazz", "Latin", "Metal", "Piano", "Pop", "R&B", "Rock",
        "Custom"};
    /** The first of the kinds of music; the ones before it change the sound for any music. */
    static final int KINDS = 10;
    static final int CUSTOM = PRESETS.length - 1;
    static final int MOST = 12; // dB, for each bar
    private static final int PHONE = 0; // All sound of the phone.
    private static final long RELEASE_MS = 3_000L;
    private final FyApp app;
    private final Handler ui = new Handler(Looper.getMainLooper());
    private final Runnable release = () -> release(PHONE);
    // Android 9 and later: exactly the ten bars. Before that, the few bands that the phone has.
    private final java.util.Map<Integer, android.media.audiofx.AudioEffect> effects = new java.util.HashMap<>();
    private boolean on, failed, releasing, simple, listening, late;
    private int preset;
    private int[] own;

    Equalizer(FyApp app) {
        this.app = app;
        load();
    }

    private void load() {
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
    boolean active() { return !effects.isEmpty(); }
    /** Turned on after music played without it: its own sound is found from the next start on. */
    boolean late() { return on && late && !AudioSessions.known(); }
    /** Whether it changes the sound of other apps. */
    boolean everywhere() { return effects.containsKey(PHONE); }

    /** False when this phone does not allow it; it then stays off. */
    boolean turn(boolean wanted) {
        if (wanted && !available()) return false;
        on = wanted;
        EventLog.add("App", "equalizer " + (on ? "on" : "off"));
        saved().edit().putBoolean("equalizer", on).apply();
        update();
        return true;
    }

    /** Takes the saved choices again, after they were put back to the defaults. */
    void reload() { load(); shape(); update(); }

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

    /** Called on every playback change, and when the web player opens or closes its sound. */
    void update() {
        // While it is off, nothing touches how the web player opens its sound.
        if (on) AudioSessions.start(this::update);
        if (app.playing && !AudioSessions.watching()) late = true;
        java.util.Set<Integer> wanted = new java.util.HashSet<>();
        if (on && !app.closing) {
            for (int session : AudioSessions.open()) wanted.add(session);
            if (!AudioSessions.known() && app.playing && alone()) wanted.add(PHONE);
        }
        for (int session : new java.util.ArrayList<>(effects.keySet())) if (!wanted.contains(session)) {
            // Songs follow each other with short silences.
            if (session == PHONE && on && !app.closing && !app.playing && !AudioSessions.known() && alone()) {
                if (!releasing) { releasing = true; ui.postDelayed(release, RELEASE_MS); }
            } else release(session);
        }
        if (app.playing && releasing) { releasing = false; ui.removeCallbacks(release); }
        if (!failed) for (int session : wanted) if (!effects.containsKey(session)) hold(session);
    }

    /** Where the web player's sound cannot be told apart, the equalizer makes way for every other sound. */
    private boolean alone() {
        android.media.AudioManager audio = app.getSystemService(android.media.AudioManager.class);
        if (!listening) {
            listening = true;
            audio.registerAudioPlaybackCallback(new android.media.AudioManager.AudioPlaybackCallback() {
                @Override public void onPlaybackConfigChanged(java.util.List<android.media.AudioPlaybackConfiguration> configs) { update(); }
            }, ui);
        }
        return audio.getActivePlaybackConfigurations().size() <= 1;
    }

    private boolean available() {
        failed = false;
        update();
        if (!effects.isEmpty()) return true;
        // Nothing plays: try it on a session without sound.
        int session = app.getSystemService(android.media.AudioManager.class).generateAudioSessionId();
        hold(session);
        release(session);
        return !failed;
    }

    private void hold(int session) {
        android.media.audiofx.AudioEffect effect = null;
        try {
            if (android.os.Build.VERSION.SDK_INT >= 28 && !simple) {
                effect = tenBars(session);
                if (effect != null && start(effect)) { effects.put(session, effect); return; }
                // This phone has the ten bars in name only.
                simple = true;
                if (effect != null) effect.release();
            }
            effect = new android.media.audiofx.Equalizer(0, session);
            if (start(effect)) { effects.put(session, effect); return; }
            effect.release();
        } catch (RuntimeException | UnsatisfiedLinkError error) {
            EventLog.w("OnlyFy", "Equalizer unavailable", error);
        }
        failed = true;
    }

    private boolean start(android.media.audiofx.AudioEffect effect) {
        try {
            shape(effect);
            return effect.setEnabled(true) == android.media.audiofx.AudioEffect.SUCCESS;
        } catch (RuntimeException error) {
            EventLog.w("OnlyFy", "Equalizer does not work", error);
            return false;
        }
    }

    /** Null where the phone lacks this effect. */
    @android.annotation.TargetApi(28)
    private static android.media.audiofx.AudioEffect tenBars(int session) {
        try {
            var settings = new android.media.audiofx.DynamicsProcessing.Config.Builder(
                android.media.audiofx.DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION, 2, true, EqualizerCurve.TONES.length, false, 0, false, 0, true)
                // Long enough to tell the deepest bars apart.
                .setPreferredFrameDuration(40);
            // Raised bars must not distort loud songs.
            settings.setLimiterAllChannelsTo(new android.media.audiofx.DynamicsProcessing.Limiter(true, true, 0, 1, 60, 10, -1, 0));
            return new android.media.audiofx.DynamicsProcessing(0, session, settings.build());
        } catch (RuntimeException error) {
            EventLog.w("OnlyFy", "No ten-bar equalizer", error);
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

    private void release(int session) {
        if (session == PHONE) { ui.removeCallbacks(release); releasing = false; }
        android.media.audiofx.AudioEffect old = effects.remove(session);
        if (old == null) return;
        try { old.release(); } catch (RuntimeException ignored) { /* Android already let it go. */ }
    }

    private void shape() {
        for (int session : new java.util.ArrayList<>(effects.keySet())) {
            try {
                shape(effects.get(session));
            } catch (RuntimeException error) {
                // Android took it away.
                release(session);
                hold(session);
            }
        }
    }

    private void shape(android.media.audiofx.AudioEffect effect) {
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
    }
}
