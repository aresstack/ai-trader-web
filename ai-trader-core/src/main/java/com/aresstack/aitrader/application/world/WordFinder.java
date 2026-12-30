package com.aresstack.aitrader.application.world;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Finds many words and phrases in a headline in one pass. The word lists of the Weltlage (places, topics, company
 * names) are long and are held against every headline of a month, so a headline is cut into words once and each word
 * is looked up, instead of trying one pattern after the other.
 *
 * <p>How a word is written in the lists:
 * <ul>
 *   <li>{@code Zoll} matches the whole word in any case, also with an s at its end ("tariff", "Japans", "China's")</li>
 *   <li>{@code =US} matches this spelling only: "US", not "us"</li>
 *   <li>{@code Zöll*} matches any ending: "Zölle", "Zöllen"</li>
 * </ul>
 * A phrase is a sequence of words; hyphens, apostrophes and other signs between them do not matter, so
 * "rate cut" is found in "rate-cut bets" and "Zölle" in "US-Zölle".
 */
public final class WordFinder {
    /**
     * One found word or phrase.
     *
     * @param term  the number {@link #add} gave it
     * @param start position of its first letter in the headline
     * @param end   position behind its last letter
     */
    public record Hit(int term, int start, int end) {
        /** Letters between this place and another; 0 when they touch or overlap. */
        public int distance(Hit other) {
            return Math.max(0, Math.max(other.start - end, start - other.end));
        }
    }

    private record Token(String text, String lower, int start, int end) {
    }

    private record Word(String text, String lower, boolean exactCase, boolean anyEnding, boolean genitive) {
        boolean matches(Token token) {
            if (exactCase) return anyEnding ? token.text().startsWith(text) : token.text().equals(text);
            if (anyEnding) return token.lower().startsWith(lower);
            if (token.lower().equals(lower)) return true;
            return genitive && token.lower().length() == lower.length() + 1 && token.lower().endsWith("s")
                    && token.lower().startsWith(lower);
        }
    }

    private record Term(int number, List<Word> words) {
    }

    private final Map<String, List<Term>> whole = new HashMap<>();
    private final Map<String, List<Term>> beginnings = new HashMap<>();
    private int longestBeginning;
    private int count;

    /** Takes a word or phrase up and answers its number; an empty text gets a number that is never found. */
    public int add(String text) {
        int number = count++;
        String written = text == null ? "" : text.strip();
        boolean exactCase = written.startsWith("=");
        if (exactCase) written = written.substring(1);
        List<Word> words = words(written, exactCase);
        if (words.isEmpty()) return number;
        Word first = words.get(0);
        Term term = new Term(number, words);
        if (first.anyEnding()) {
            beginnings.computeIfAbsent(first.lower(), key -> new ArrayList<>(1)).add(term);
            longestBeginning = Math.max(longestBeginning, first.lower().length());
        } else {
            whole.computeIfAbsent(first.lower(), key -> new ArrayList<>(1)).add(term);
        }
        return number;
    }

    private static List<Word> words(String written, boolean exactCase) {
        List<Word> words = new ArrayList<>();
        int start = -1;
        for (int at = 0; at <= written.length(); at++) {
            boolean part = at < written.length() && Character.isLetterOrDigit(written.charAt(at));
            if (part && start < 0) start = at;
            if (part || start < 0) continue;
            String text = written.substring(start, at);
            boolean anyEnding = at < written.length() && written.charAt(at) == '*';
            words.add(new Word(text, text.toLowerCase(Locale.ROOT), exactCase, anyEnding, false));
            start = -1;
        }
        if (!words.isEmpty() && !exactCase) {
            Word last = words.get(words.size() - 1);
            if (!last.anyEnding()) words.set(words.size() - 1, new Word(last.text(), last.lower(), false, false, true));
        }
        return words;
    }

    /** Everything found, in the order of the headline; a term is listed at each place it stands. */
    public List<Hit> find(String headline) {
        if (headline == null || headline.isBlank()) return List.of();
        List<Token> tokens = tokens(headline);
        List<Hit> hits = new ArrayList<>();
        for (int at = 0; at < tokens.size(); at++) {
            String lower = tokens.get(at).lower();
            collect(whole.get(lower), tokens, at, hits);
            if (lower.length() > 1 && lower.endsWith("s")) collect(whole.get(lower.substring(0, lower.length() - 1)), tokens, at, hits);
            for (int length = Math.min(longestBeginning, lower.length()); length > 0; length--) {
                collect(beginnings.get(lower.substring(0, length)), tokens, at, hits);
            }
        }
        return hits;
    }

    private static void collect(Collection<Term> terms, List<Token> tokens, int at, List<Hit> hits) {
        if (terms == null) return;
        for (Term term : terms) {
            List<Word> words = term.words();
            if (at + words.size() > tokens.size()) continue;
            boolean matches = true;
            for (int index = 0; index < words.size() && matches; index++) matches = words.get(index).matches(tokens.get(at + index));
            if (!matches) continue;
            hits.add(new Hit(term.number(), tokens.get(at).start(), tokens.get(at + words.size() - 1).end()));
        }
    }

    private static List<Token> tokens(String headline) {
        List<Token> tokens = new ArrayList<>();
        int start = -1;
        for (int at = 0; at <= headline.length(); at++) {
            boolean part = at < headline.length() && Character.isLetterOrDigit(headline.charAt(at));
            if (part && start < 0) start = at;
            if (part || start < 0) continue;
            String text = headline.substring(start, at);
            tokens.add(new Token(text, text.toLowerCase(Locale.ROOT), start, at));
            start = -1;
        }
        return tokens;
    }
}
