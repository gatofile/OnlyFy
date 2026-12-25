package app.onlyfy;

import java.util.List;

/** The letters to search with in the car. */
final class CarKeys {
    private static final String LATIN = "ABCDEFGHIJKLMNOPQRSTUVWXYZ";

    /** The language's own alphabet first, if it has another one. */
    static List<String> of(String language) {
        String own = switch (language) {
            case "el" -> "ΑΒΓΔΕΖΗΘΙΚΛΜΝΞΟΠΡΣΤΥΦΧΨΩ";
            case "ru" -> "АБВГДЕЁЖЗИЙКЛМНОПРСТУФХЦЧШЩЪЫЬЭЮЯ";
            case "uk" -> "АБВГҐДЕЄЖЗИІЇЙКЛМНОПРСТУФХЦЧШЩЬЮЯ";
            case "he" -> "אבגדהוזחטיכךלמםנןסעפףצץקרשת";
            case "ar" -> "اأإآبتثجحخدذرزسشصضطظعغفقكلمنهةويىءئؤ";
            default -> "";
        };
        return List.of((own + LATIN).split(""));
    }

    private CarKeys() {}
}
