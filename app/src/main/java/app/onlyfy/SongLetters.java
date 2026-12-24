package app.onlyfy;

import java.text.Collator;
import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Function;

/** Songs of a list by the first letter of their title, for Jump to letter. */
final class SongLetters {
    static final String DIGITS = "123", OTHER = "#";
    private static final String TO = "–";
    /** A shorter list is on the screen almost whole. */
    static final int FROM = 10;

    private SongLetters() {}

    /** Accents do not count, and neither does what stands before the first letter: "(Él" is E. */
    static String of(String title) {
        String plain = Normalizer.normalize(title == null ? "" : title, Normalizer.Form.NFD);
        for (int i = 0; i < plain.length(); ) {
            int letter = plain.codePointAt(i);
            if (Character.isDigit(letter)) return DIGITS;
            if (Character.isLetter(letter)) {
                String upper = new String(Character.toChars(letter)).toUpperCase(Locale.ROOT);
                return new String(Character.toChars(upper.codePointAt(0)));
            }
            i += Character.charCount(letter);
        }
        return OTHER;
    }

    private static Comparator<String> letters(Collator order) {
        return Comparator.<String>comparingInt(name -> DIGITS.equals(name) ? 0 : OTHER.equals(name) ? 2 : 1)
            .thenComparing(order::compare).thenComparing(Comparator.naturalOrder());
    }

    /** The songs of one place of {@link #groups}: "A", or "A–C" with everything in between. */
    static <T> List<T> within(List<T> songs, Function<T, String> title, String place) {
        Comparator<String> letters = letters(Collator.getInstance());
        String[] ends = place.split(TO, 2);
        List<T> found = new ArrayList<>();
        for (T song : songs) {
            String letter = of(title.apply(song));
            if (letters.compare(letter, ends[0]) >= 0 && letters.compare(letter, ends[ends.length - 1]) <= 0) found.add(song);
        }
        return found;
    }

    /** Every song exactly once, in alphabetical order. With more letters than the car
     * can show, neighbours share a place: "A–C". */
    static <T> Map<String, List<T>> groups(List<T> songs, Function<T, String> title, int places) {
        Collator order = Collator.getInstance();
        Map<String, List<T>> single = new TreeMap<>(letters(order));
        for (T song : songs) single.computeIfAbsent(of(title.apply(song)), name -> new ArrayList<>()).add(song);
        for (List<T> group : single.values())
            group.sort((first, second) -> order.compare(title.apply(first), title.apply(second)));
        int room = Math.max(1, places);
        if (single.size() <= room) return new LinkedHashMap<>(single);
        Map<String, List<T>> shared = new LinkedHashMap<>();
        List<String> names = new ArrayList<>(single.keySet());
        for (int place = 0; place < room; place++) {
            List<String> part = names.subList(place * names.size() / room, (place + 1) * names.size() / room);
            List<T> together = new ArrayList<>();
            for (String name : part) together.addAll(single.get(name));
            shared.put(part.size() == 1 ? part.get(0) : part.get(0) + TO + part.get(part.size() - 1), together);
        }
        return shared;
    }
}
