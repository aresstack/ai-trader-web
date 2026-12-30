package com.aresstack.aitrader.application.daily;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Cuts a text into its sentences. A dot ends a sentence only when a new one can begin behind it: not in
 * "14. Januar", "3. Quartal", "z. B." or "Demo Inc. meldet".
 */
public final class ReportSentences {
    private static final Set<String> SHORT = Set.of("z", "b", "d", "h", "u", "a", "i", "r", "ca", "bzw", "usw", "ggf", "inkl", "mio", "mrd", "bio", "tsd",
            "nr", "dr", "prof", "st", "inc", "corp", "co", "ltd", "vs", "ag", "sog", "mind", "max", "min", "evtl", "etc", "abs", "jr", "s", "n", "v");
    private static final Set<String> AFTER_ORDINAL = Set.of("januar", "februar", "märz", "april", "mai", "juni", "juli", "august", "september",
            "oktober", "november", "dezember", "quartal", "halbjahr", "platz", "handelstag", "tag", "woche", "mal", "jahrhundert");

    private ReportSentences() {
    }

    public static List<String> of(String text) {
        List<String> sentences = new ArrayList<>();
        String all = text == null ? "" : text;
        int from = 0;
        for (int i = 0; i < all.length(); i++) {
            char c = all.charAt(i);
            if (c == '\n') {
                add(sentences, all.substring(from, i));
                from = i + 1;
                continue;
            }
            if (c != '.' && c != '!' && c != '?' && c != '…') continue;
            int end = i + 1;
            while (end < all.length() && ".!?…“”\"»)".indexOf(all.charAt(end)) >= 0) end++;
            if (end < all.length() && !space(all.charAt(end))) continue;
            if (c == '.' && end == i + 1 && !ends(all, i, end)) continue;
            add(sentences, all.substring(from, end));
            from = end;
            i = end - 1;
        }
        add(sentences, all.substring(Math.min(from, all.length())));
        return sentences;
    }

    /** Whether the dot at {@code at} ends its sentence, judged by the word before it and what follows. */
    private static boolean ends(String text, int at, int end) {
        int next = end;
        while (next < text.length() && space(text.charAt(next))) next++;
        if (next >= text.length()) return true;
        if (Character.isLowerCase(text.charAt(next))) return false;
        int start = at;
        while (start > 0 && Character.isLetterOrDigit(text.charAt(start - 1))) start--;
        String word = text.substring(start, at).toLowerCase(Locale.GERMAN);
        if (word.isEmpty()) return true;
        if (word.chars().allMatch(Character::isDigit)) {
            int stop = next;
            while (stop < text.length() && Character.isLetter(text.charAt(stop))) stop++;
            return !AFTER_ORDINAL.contains(text.substring(next, stop).toLowerCase(Locale.GERMAN));
        }
        if (!SHORT.contains(word)) return true;
        // "Mrd." in the middle of a figure goes on with its currency; "Demo Inc." before a capital may be the end.
        return Set.of("inc", "corp", "co", "ltd", "ag", "usw", "etc").contains(word);
    }

    private static boolean space(char c) {
        return Character.isWhitespace(c) || c == '\u00A0' || c == '\u202F';
    }

    private static void add(List<String> sentences, String sentence) {
        String text = sentence.strip();
        while (!text.isEmpty() && space(text.charAt(0))) text = text.substring(1).strip();
        if (!text.isEmpty()) sentences.add(text);
    }
}
