package app.onlyfy;

/** How much louder or quieter each tone gets. */
final class EqualizerCurve {
    /** The tones of the bars, in hertz. */
    static final int[] TONES = {31, 62, 125, 250, 500, 1_000, 2_000, 4_000, 8_000, 16_000};
    /** In decibels, in the order of the names in Equalizer. The last one is the user's own. */
    private static final int[][] PRESETS = {
        {0, 0, 0, 0, 0, 0, 0, 0, 0, 0},
        {6, 6, 5, 3, 1, 0, 0, 0, 0, 0},
        {10, 10, 8, 5, 1, 0, 0, 0, 0, 1},
        {-6, -6, -5, -3, -1, 0, 0, 0, 0, 0},
        {0, 0, 0, 0, 0, 1, 2, 4, 6, 6},
        {0, 0, 0, 0, 0, -1, -2, -4, -6, -6},
        {-4, -4, -3, -1, 2, 4, 4, 4, 2, 1},
        {6, 5, 2, 0, -1, -1, 0, 2, 5, 4},
        // They cannot play the deepest tones, only rattle.
        {-6, -2, 3, 4, 2, 0, 1, 3, 4, 3},
        {-8, -6, -2, 0, 2, 4, 5, 3, 0, -3},
        {4, 4, 3, 1, 1, 1, 3, 3, 3, 2},
        {4, 4, 3, 2, 0, -1, 0, 2, 3, 4},
        {6, 6, 4, 2, 0, 0, 1, 2, 3, 4},
        {5, 5, 3, 0, -2, 1, 1, 2, 5, 6},
        {6, 6, 3, 3, -1, -1, 1, 0, 2, 3},
        {4, 3, 1, 2, -1, -1, 0, 1, 3, 4},
        {4, 3, 0, 0, -1, -1, -1, 0, 3, 5},
        {5, 5, 4, 0, -3, -2, 1, 4, 5, 5},
        {2, 1, 0, 2, 2, 1, 3, 4, 3, 3},
        {-1, -1, 1, 2, 4, 4, 3, 1, -1, -1},
        {3, 7, 6, 2, -2, -1, 2, 2, 3, 3},
        {5, 5, 4, 2, -1, -1, 1, 3, 4, 5},
    };

    private EqualizerCurve() {}

    static int presets() { return PRESETS.length; }
    static int[] preset(int preset) { return PRESETS[preset].clone(); }

    /** For phones whose equalizer has other tones than the bars. */
    static double level(int[] bars, double tone) {
        if (tone <= TONES[0]) return bars[0];
        for (int i = 1; i < TONES.length; i++) if (tone <= TONES[i])
            return bars[i - 1] + (bars[i] - bars[i - 1]) * Math.log(tone / TONES[i - 1]) / Math.log(TONES[i] / (double)TONES[i - 1]);
        return bars[bars.length - 1];
    }

    /** Null for anything that is not ten levels. */
    static int[] parse(String saved, int most) {
        String[] parts = saved == null ? new String[0] : saved.split(",");
        if (parts.length != TONES.length) return null;
        int[] bars = new int[parts.length];
        try {
            for (int i = 0; i < bars.length; i++) bars[i] = Math.max(-most, Math.min(most, Integer.parseInt(parts[i])));
        } catch (NumberFormatException error) { return null; }
        return bars;
    }

    static String text(int[] bars) {
        StringBuilder text = new StringBuilder();
        for (int bar : bars) text.append(text.length() == 0 ? "" : ",").append(bar);
        return text.toString();
    }
}
