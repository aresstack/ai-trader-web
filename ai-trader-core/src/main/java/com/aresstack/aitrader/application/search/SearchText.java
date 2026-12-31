package com.aresstack.aitrader.application.search;

import java.text.Normalizer;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Brings names and what people type into one form, so that "Münchener Rück" and "muenchener rueck", "E.ON" and
 * "eon" or "L'Oréal" and "loreal" meet.
 */
public final class SearchText {
    private static final Pattern MARKS = Pattern.compile("\\p{M}+");
    private static final Pattern SEPARATORS = Pattern.compile("[^a-z0-9]+");
    /** "Johnson and Johnson" is "Johnson &amp; Johnson", "The Coca-Cola Company" is Coca-Cola. */
    private static final Set<String> FILLERS = Set.of("and", "und", "the", "statt");
    /** Legal forms, share classes and calculation notes at the end of a name. */
    private static final Set<String> NAME_ENDINGS = Set.of("ag", "se", "kgaa", "kg", "gmbh", "inc", "corp", "corporation",
            "co", "company", "ltd", "limited", "plc", "nv", "sa", "spa", "asa", "ab", "oyj", "group", "gruppe", "holding",
            "holdings", "adr", "ads", "gdr", "sp", "spons", "index", "performance", "aktie", "inh", "na", "nam",
            "vz", "vzo", "st", "reg", "new", "cl", "class", "on", "dl", "eo", "sf", "ls", "hd", "yc", "sk", "nk", "dk");
    /** What may be left out at the end of a search text without changing what is meant. */
    private static final Set<String> QUERY_ENDINGS = Set.of("ag", "se", "kgaa", "gmbh", "inc", "corp", "corporation",
            "co", "company", "ltd", "limited", "plc", "nv", "sa", "spa", "asa", "ab", "oyj", "group", "holding", "holdings");

    private SearchText() {
    }

    /** Whether two names differ in spelling, legal form or share class only: "Allianz" and "ALLIANZ SE NA O.N.". */
    public static boolean sameName(String left, String right) {
        return core(words(fold(left))).equals(core(words(fold(right))));
    }

    /** Whether two names have a word in common that says something about the company. */
    public static boolean related(String left, String right) {
        List<String> known = core(words(fold(right)));
        return core(words(fold(left))).stream().anyMatch(known::contains);
    }

    /** Lower case, umlauts written out, no accents, every separator one blank. */
    static String fold(String text) {
        if (text == null || text.isBlank()) return "";
        String plain = Normalizer.normalize(text, Normalizer.Form.NFC).toLowerCase(Locale.ROOT)
                .replace("ä", "ae").replace("ö", "oe").replace("ü", "ue").replace("ß", "ss")
                .replace("ø", "o").replace("æ", "ae").replace("å", "a").replace("ł", "l");
        plain = MARKS.matcher(Normalizer.normalize(plain, Normalizer.Form.NFD)).replaceAll("");
        return SEPARATORS.matcher(plain).replaceAll(" ").strip();
    }

    /** People also leave the dots of an umlaut out: "Munchen" for "München". Expects folded text. */
    static String loose(String folded) {
        return folded.replace("ae", "a").replace("oe", "o").replace("ue", "u");
    }

    /** The words of a folded text without those that say nothing. */
    static List<String> words(String folded) {
        if (folded.isEmpty()) return List.of();
        List<String> all = List.of(folded.split(" "));
        List<String> telling = all.stream().filter(word -> !FILLERS.contains(word)).toList();
        return telling.isEmpty() ? all : telling;
    }

    /** The words of a name without legal form, share class and nominal value at its end. */
    static List<String> core(List<String> name) {
        return without(name, true);
    }

    /** The words of a search text without a legal form at its end. */
    static List<String> queryCore(List<String> query) {
        return without(query, false);
    }

    private static List<String> without(List<String> words, boolean name) {
        int end = words.size();
        while (end > 1) {
            String last = words.get(end - 1);
            boolean dropped = name
                    ? NAME_ENDINGS.contains(last) || last.length() == 1 && !Character.isDigit(last.charAt(0)) || nominal(last)
                    : QUERY_ENDINGS.contains(last);
            // "E.ON" must not shrink to "e".
            if (!dropped || letters(words, end - 1) < 2) break;
            end--;
        }
        return words.subList(0, end);
    }

    /** "01" or "0001", what is left of a nominal value such as "DL-,01". */
    private static boolean nominal(String word) {
        return word.length() > 1 && word.charAt(0) == '0' && word.chars().allMatch(Character::isDigit);
    }

    private static int letters(List<String> words, int count) {
        int letters = 0;
        for (int i = 0; i < count; i++) letters += words.get(i).length();
        return letters;
    }

    /**
     * Number of typing errors between two texts: a wrong, missing, extra or swapped letter counts one.
     *
     * @return the distance, or {@code limit + 1} as soon as it is larger than {@code limit}
     */
    static int distance(String left, String right, int limit) {
        if (Math.abs(left.length() - right.length()) > limit) return limit + 1;
        int[] beforeLast = new int[right.length() + 1];
        int[] last = new int[right.length() + 1];
        int[] row = new int[right.length() + 1];
        for (int j = 0; j <= right.length(); j++) last[j] = j;
        for (int i = 1; i <= left.length(); i++) {
            row[0] = i;
            int smallest = i;
            for (int j = 1; j <= right.length(); j++) {
                int cost = left.charAt(i - 1) == right.charAt(j - 1) ? 0 : 1;
                int value = Math.min(Math.min(row[j - 1], last[j]) + 1, last[j - 1] + cost);
                if (i > 1 && j > 1 && left.charAt(i - 1) == right.charAt(j - 2) && left.charAt(i - 2) == right.charAt(j - 1)) {
                    value = Math.min(value, beforeLast[j - 2] + 1);
                }
                row[j] = value;
                smallest = Math.min(smallest, value);
            }
            if (smallest > limit) return limit + 1;
            int[] spare = beforeLast;
            beforeLast = last;
            last = row;
            row = spare;
        }
        return Math.min(last[right.length()], limit + 1);
    }
}
