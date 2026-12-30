package com.aresstack.aitrader.application.search;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;

/** Everything one instrument is called, prepared once for comparing it with search texts. */
final class SearchNames {
    /** Shorter texts stand inside so many names that this says nothing. */
    private static final int SHORTEST_INSIDE = 3;

    /**
     * One name in its different forms.
     *
     * @param words   its words without legal form and share class at the end, folded
     * @param core    the same without blanks
     * @param compact all letters and digits of the full name without blanks
     * @param loose   the name with umlauts read as plain vowels; {@code null} when that makes no difference
     */
    private record Name(List<String> words, String core, String compact, Name loose) {
        static Name of(String folded) {
            String loose = SearchText.loose(folded);
            List<String> all = SearchText.words(folded);
            List<String> words = SearchText.core(all);
            return new Name(words, String.join("", words), String.join("", all), loose.equals(folded) ? null : of(loose));
        }
    }

    private final List<Name> names;

    private SearchNames(List<Name> names) {
        this.names = names;
    }

    static SearchNames of(List<String> texts) {
        List<Name> names = new ArrayList<>();
        for (String text : texts) {
            String folded = SearchText.fold(text);
            if (!folded.isEmpty()) names.add(Name.of(folded));
        }
        return new SearchNames(List.copyOf(names));
    }

    /**
     * The best agreement of any of the names with what was typed; typing errors are not considered.
     *
     * @param prominent whether a word that merely ends with the text counts like the whole word: "dax" means the
     *                  MDAX and the TecDAX, too
     */
    SearchFit fit(SearchQuery query, boolean prominent) {
        SearchFit best = SearchFit.NONE;
        for (Name name : names) {
            for (SearchQuery.Form typed : query.forms()) {
                SearchFit fit = compare(typed, name, prominent);
                if (fit.better(best)) best = fit;
            }
            if (name.loose() == null && !query.loosened()) continue;
            for (SearchQuery.Form typed : query.looseForms()) {
                SearchFit fit = compare(typed, name.loose() == null ? name : name.loose(), prominent);
                SearchFit weaker = new SearchFit(fit.tier(), fit.distance() + 1);
                if (weaker.better(best)) best = weaker;
            }
        }
        return best;
    }

    private static SearchFit compare(SearchQuery.Form typed, Name name, boolean prominent) {
        // "MS" is no worse a way to write "M&S", but Morgan Stanley is really called that.
        if (name.compact().equals(typed.compact())) return new SearchFit(SearchFit.Tier.FULL, name.words().equals(typed.core()) ? 0 : 1);
        String wanted = typed.coreCompact();
        if (name.core().equals(wanted)) return SearchFit.of(SearchFit.Tier.NAME);
        int missing = 0;
        boolean telling = false;
        boolean begins = true;
        for (String word : typed.core()) {
            if (name.words().contains(word)) {
                telling = telling || word.length() > 1;
                continue;
            }
            missing++;
            // Next to other words a single letter begins far too much: "1&1", "E.ON".
            begins = begins && (word.length() > 1 || typed.core().size() == 1) && any(name.words(), part -> part.startsWith(word));
        }
        // A single letter begins a name; as a word of its own it is an initial or a share class.
        if (missing == 0) return SearchFit.of(wanted.length() == 1 ? SearchFit.Tier.BEGINNINGS : SearchFit.Tier.WORDS);
        boolean longEnough = wanted.length() >= SHORTEST_INSIDE;
        if (prominent && longEnough && any(name.words(), part -> part.endsWith(wanted))) return SearchFit.of(SearchFit.Tier.WORDS);
        if (begins || name.core().startsWith(wanted)) return SearchFit.of(SearchFit.Tier.BEGINNINGS);
        if (longEnough && name.core().contains(wanted)) return SearchFit.of(SearchFit.Tier.INSIDE);
        return telling ? new SearchFit(SearchFit.Tier.PARTLY, missing) : SearchFit.NONE;
    }

    private static boolean any(List<String> words, Predicate<String> test) {
        for (String word : words) if (test.test(word)) return true;
        return false;
    }

    /** Whether one of the names differs from what was typed by a typing error only; {@link SearchFit#NONE} otherwise. */
    SearchFit similar(SearchQuery query) {
        int best = Integer.MAX_VALUE;
        for (SearchQuery.Form typed : query.forms()) {
            int limit = errorsAllowed(typed.coreCompact());
            if (limit == 0) continue;
            for (Name name : names) {
                int errors = Math.min(SearchText.distance(typed.coreCompact(), name.core(), limit),
                        SearchText.distance(typed.compact(), name.compact(), limit));
                if (errors <= limit) best = Math.min(best, errors);
            }
        }
        return best == Integer.MAX_VALUE ? SearchFit.NONE : new SearchFit(SearchFit.Tier.SIMILAR, best);
    }

    /** In a short text nearly every other letter gives another name, so only longer ones may be misspelt. */
    private static int errorsAllowed(String typed) {
        return typed.length() < 4 ? 0 : typed.length() < 8 ? 1 : 2;
    }
}
