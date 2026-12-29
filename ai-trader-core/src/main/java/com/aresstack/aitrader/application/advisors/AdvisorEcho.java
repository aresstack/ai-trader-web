package com.aresstack.aitrader.application.advisors;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Tells whether what the microphone understood on the phone is the advisor's own answer coming back from the
 * loudspeakers. The voice sorts its own sound out itself; this is the second look, from what the advisor
 * actually answered, because an echo taken for a question cuts the next answer off and is answered in turn
 * (seen in the first real conversation: the user's side of it held the advisor's own sentences).
 */
final class AdvisorEcho {
    private AdvisorEcho() {
    }

    /**
     * @param heard what was understood as the user's turn
     * @param said  what the advisor said lately, e.g. its last answers
     * @return true for a sentence or more of which nearly every longer word is one the advisor just said; a
     *         short turn is never an echo, "ja" and "nein" are in every answer
     */
    static boolean of(String heard, List<String> said) {
        List<String> words = words(heard);
        if (words.size() < 5) return false;
        Set<String> own = new HashSet<>();
        for (String text : said) own.addAll(words(text));
        int longer = 0, found = 0;
        for (String word : words) {
            if (word.length() < 4) continue;
            longer++;
            if (known(word, own)) found++;
        }
        return longer >= 3 && found * 100 >= longer * 85;
    }

    private static boolean known(String word, Set<String> own) {
        if (own.contains(word)) return true;
        for (String other : own) {
            if (other.length() < 4) continue;
            // Through loudspeaker, room and recognition an ending changes or a letter is off.
            if (other.startsWith(word) || word.startsWith(other)) return true;
            if (word.length() >= 5 && Math.abs(word.length() - other.length()) <= 1 && distance(word, other) <= 1) return true;
        }
        return false;
    }

    private static List<String> words(String text) {
        List<String> words = new ArrayList<>();
        if (text == null) return words;
        for (String piece : text.toLowerCase(Locale.GERMAN).split("[^\\p{L}]+")) if (!piece.isEmpty()) words.add(piece);
        return words;
    }

    private static int distance(String a, String b) {
        int[] before = new int[b.length() + 1], now = new int[b.length() + 1];
        for (int j = 0; j <= b.length(); j++) before[j] = j;
        for (int i = 1; i <= a.length(); i++) {
            now[0] = i;
            for (int j = 1; j <= b.length(); j++) {
                now[j] = Math.min(Math.min(now[j - 1], before[j]) + 1,
                        before[j - 1] + (a.charAt(i - 1) == b.charAt(j - 1) ? 0 : 1));
            }
            int[] swap = before;
            before = now;
            now = swap;
        }
        return before[b.length()];
    }
}
