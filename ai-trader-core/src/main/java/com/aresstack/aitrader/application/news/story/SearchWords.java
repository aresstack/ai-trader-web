package com.aresstack.aitrader.application.news.story;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;
import java.util.function.Function;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * The words somebody searches the news for. All of them have to occur, in any order; in quotation marks the exact
 * wording counts. Capitals, and dots and apostrophes inside a word, do not matter: "eon" finds "E.ON".
 *
 * <p>A short word is only found where a word begins: whoever looks for SAP does not mean "disappointing". Written in
 * capitals it is an abbreviation and stands alone: "KI" finds "KI-Boom", but not "Kirche". A company is also found by its
 * other names, so "VW" finds what is written about Volkswagen, and no headline writes "SAP SE".
 */
final class SearchWords {
    private static final int SHORT = 3;
    private static final String QUOTES = "\"„“”«»";
    private static final Pattern PART = Pattern.compile("[" + QUOTES + "]([^" + QUOTES + "]+)[" + QUOTES + "]|[^\\s" + QUOTES + "]+");
    private static final Pattern BETWEEN = Pattern.compile("[-–—/,;:]+");
    private static final Set<String> LEGAL_FORMS = Set.of("ag", "se", "inc", "inc.", "corp", "corp.", "plc", "nv", "n.v.", "kgaa", "ltd", "ltd.", "gmbh");

    /**
     * One word or, in quotation marks, several.
     *
     * @param begins    whether it has to stand at the beginning of a word
     * @param alone     whether the word has to end with it
     * @param companies ISINs of the companies that are called so
     */
    private record Word(String text, boolean begins, boolean alone, Set<String> companies) {
        boolean in(String said) {
            for (int at = said.indexOf(text); at >= 0; at = said.indexOf(text, at + 1)) {
                if (begins && at > 0 && Character.isLetterOrDigit(said.charAt(at - 1))) continue;
                if (!alone || ends(said, at + text.length())) return true;
            }
            return false;
        }

        /** The s of a genitive belongs to it: "BMWs". */
        private static boolean ends(String said, int end) {
            int after = end < said.length() && said.charAt(end) == 's' ? end + 1 : end;
            return after == said.length() || !Character.isLetterOrDigit(said.charAt(after));
        }

        boolean fits(String said, Collection<String> about) {
            return in(said) || companies.stream().anyMatch(about::contains);
        }
    }

    private final List<Word> words;
    /** The companies all words together are a name of: "Munich Re". */
    private final Set<String> companies;

    private SearchWords(List<Word> words, Set<String> companies) {
        this.words = List.copyOf(words);
        this.companies = Set.copyOf(companies);
    }

    /** @param named ISINs of the companies a text names, spelled as in a headline */
    static SearchWords of(String typed, Function<String, Set<String>> named) {
        List<Word> words = new ArrayList<>();
        List<String> pieces = new ArrayList<>();
        boolean quoted = false;
        for (Matcher parts = PART.matcher(typed == null ? "" : typed); parts.find(); ) {
            if (parts.group(1) != null) {
                quoted = true;
                String phrase = plain(parts.group(1).strip());
                if (!phrase.isEmpty()) words.add(new Word(phrase, true, true, Set.of()));
                continue;
            }
            Arrays.stream(BETWEEN.split(parts.group())).filter(piece -> !piece.isBlank()).forEach(pieces::add);
        }
        if (pieces.stream().anyMatch(piece -> !legalForm(piece))) pieces.removeIf(SearchWords::legalForm);
        for (String piece : pieces) {
            boolean small = piece.length() <= SHORT;
            words.add(new Word(plain(piece), small, small && piece.length() > 1 && piece.chars().allMatch(Character::isUpperCase), called(piece, named)));
        }
        return new SearchWords(words, quoted ? Set.of() : calledTogether(pieces, named));
    }

    private static boolean legalForm(String word) {
        return LEGAL_FORMS.contains(word.toLowerCase(Locale.ROOT));
    }

    /** The companies with this name, however it was typed. */
    private static Set<String> called(String name, Function<String, Set<String>> named) {
        Set<String> found = new HashSet<>(named.apply(name));
        found.addAll(named.apply(name.toUpperCase(Locale.ROOT)));
        found.addAll(named.apply(Arrays.stream(name.split(" ")).map(word -> word.substring(0, 1).toUpperCase(Locale.ROOT) + word.substring(1).toLowerCase(Locale.ROOT))
                .collect(Collectors.joining(" "))));
        return found;
    }

    /** The companies only all pieces together are a name of; those a part of them names are found by that part already. */
    private static Set<String> calledTogether(List<String> pieces, Function<String, Set<String>> named) {
        if (pieces.size() < 2 || pieces.size() > 4) return Set.of();
        Set<String> found = called(String.join(" ", pieces), named);
        if (found.isEmpty()) return found;
        found.removeAll(called(String.join(" ", pieces.subList(1, pieces.size())), named));
        found.removeAll(called(String.join(" ", pieces.subList(0, pieces.size() - 1)), named));
        return found;
    }

    boolean none() {
        return words.isEmpty();
    }

    /**
     * Whether all words occur.
     *
     * @param said  what the news say, as {@link #plain} writes it
     * @param about ISINs of the companies they are about
     */
    boolean fit(String said, Collection<String> about) {
        return companies.stream().anyMatch(about::contains) || words.stream().allMatch(word -> word.fits(said, about));
    }

    /** Whether all words would occur if any of these were said as well, each as {@link #plain} writes it. */
    boolean fitWithAny(Collection<String> labels, String said, Collection<String> about) {
        return words.stream().allMatch(word -> word.fits(said, about) || labels.stream().anyMatch(word::in));
    }

    /** Small letters, without the dots and apostrophes inside of words. */
    static String plain(String text) {
        String small = text.toLowerCase(Locale.ROOT);
        StringBuilder plain = new StringBuilder(small.length());
        for (int k = 0; k < small.length(); k++) {
            char sign = small.charAt(k);
            boolean inside = (sign == '.' || sign == '\'' || sign == '’') && k > 0 && k + 1 < small.length()
                    && Character.isLetter(small.charAt(k - 1)) && Character.isLetter(small.charAt(k + 1));
            if (!inside) plain.append(sign);
        }
        return plain.toString();
    }
}
