package app.onlyfy;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

public final class SongLettersTest {
    public static void main(String[] args) {
        String[][] wanted = {{"Counting Stars", "C"}, {"élan", "E"}, {"(I Can't Get No) Satisfaction", "I"}, {"  hello", "H"},
            {"7 rings", "123"}, {"...", "#"}, {"", "#"}, {"Ça va", "C"}, {"Ода", "О"}, {"愛", "愛"}};
        for (String[] pair : wanted) same(pair[1], SongLetters.of(pair[0]), pair[0]);
        same("#", SongLetters.of(null), "no title");
        List<String> songs = List.of("Moonlight", "7 rings", "banana", "Apple", "?", "Zebra", "Ática", "Mango", "apple pie");
        same("{123=[7 rings], A=[Apple, apple pie, Ática], B=[banana], M=[Mango, Moonlight], Z=[Zebra], #=[?]}",
            SongLetters.groups(songs, song -> song, 100).toString(), "order");
        same("[123–B, M–#]", SongLetters.groups(songs, song -> song, 2).keySet().toString(), "shared places");
        List<String> many = new ArrayList<>();
        for (int i = 0; i < 1000; i++) many.add((char) ('A' + i * 7 % 26) + " song " + i);
        for (int places : new int[]{1, 2, 3, 6, 25, 26, 100}) {
            Map<String, List<String>> groups = SongLetters.groups(many, song -> song, places);
            List<String> all = new ArrayList<>();
            groups.values().forEach(all::addAll);
            if (groups.size() > places || all.size() != 1000 || !new java.util.HashSet<>(all).equals(new java.util.HashSet<>(many)))
                throw new AssertionError("Lost songs or used too many places: " + places);
        }
        same("300", String.valueOf(SongLetters.rowsPerLetter(Map.of("A", many), 300)), "one letter");
        same("11", String.valueOf(SongLetters.rowsPerLetter(SongLetters.groups(many, song -> song, 300), 300)), "26 letters in 300 rows");
        same("1", String.valueOf(SongLetters.rowsPerLetter(SongLetters.groups(many, song -> song, 300), 26)), "only letters");
        System.out.println("PASS: every song is under exactly one letter, in as many places as the car allows");
    }

    private static void same(String wanted, String got, String name) {
        if (!wanted.equals(got)) throw new AssertionError(name + ": expected " + wanted + ", got " + got);
    }
}
