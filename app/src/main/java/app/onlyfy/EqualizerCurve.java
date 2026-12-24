package app.onlyfy;

/** How much louder or quieter each tone gets. Phones have bands at different tones, so this is a curve. */
final class EqualizerCurve {
    private static final double[] TONES = {60, 230, 910, 3_600, 14_000};
    /** In the order of the names in Equalizer. */
    private static final double[][] PRESETS = {
        {0, 0, 0, 0, 0},
        {5, 3, -1, 3, 5},
        {-1, 2, 4, 2, -1},
        {-4, -1, 4, 4, 1},
        {6, 3, 0, 2, 4},
        {4, 2, -1, 2, 4},
    };

    private EqualizerCurve() {}

    static int presets() { return PRESETS.length; }

    /** In decibels, for a tone in hertz. */
    static double level(int preset, double bass, double treble, double tone) {
        double place = Math.log(Math.max(1, tone));
        // Bass fades out up to 500 Hz; treble comes in from 2 kHz.
        return between(PRESETS[preset], place) + bass * fade(place, Math.log(500), Math.log(100)) +
            treble * fade(place, Math.log(2_000), Math.log(8_000));
    }

    private static double fade(double place, double none, double all) {
        return Math.max(0, Math.min(1, (place - none) / (all - none)));
    }

    private static double between(double[] levels, double place) {
        if (place <= Math.log(TONES[0])) return levels[0];
        for (int i = 1; i < TONES.length; i++) {
            double left = Math.log(TONES[i - 1]), right = Math.log(TONES[i]);
            if (place <= right) return levels[i - 1] + (levels[i] - levels[i - 1]) * (place - left) / (right - left);
        }
        return levels[levels.length - 1];
    }
}
