package com.aresstack.aitrader.application.watchlist.many;

import com.aresstack.aitrader.application.search.SearchText;
import com.aresstack.aitrader.domain.Instrument;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * Finds the security that is meant by what somebody has written down: by its number where one is named, else by its name, the way
 * the search of the program does. Asks the broker, so it is never used on the thread of the interface.
 */
public final class ValueLookup {
    /** The search of the program. */
    public interface Search {
        /** What fits a text, the best hit first. */
        List<Instrument> find(String text);

        /** Whether the text leaves no doubt that this one is meant. */
        boolean means(String text, Instrument instrument);

        /** What people call it. */
        String name(Instrument instrument);
    }

    /**
     * @param hits what may be meant, the most likely first; empty when nothing fits
     * @param sure whether the first one is meant without any doubt
     */
    public record Answer(List<Instrument> hits, boolean sure) {
        static final Answer NOTHING = new Answer(List.of(), false);

        public Answer {
            hits = List.copyOf(hits);
        }

        public Optional<Instrument> best() {
            return hits.stream().findFirst();
        }
    }

    /** Further down nobody looks for what he means. */
    private static final int HITS = 12;

    private final Search search;

    public ValueLookup(Search search) {
        this.search = search;
    }

    /** @throws RuntimeException when the search itself has failed, e.g. without a connection */
    public Answer find(WrittenValue value) {
        boolean numbered = false;
        for (String number : List.of(value.isin(), value.wkn())) {
            if (number.isEmpty()) continue;
            Answer exact = first(search.find(number), hit -> number.equalsIgnoreCase(hit.isin().strip()) || number.equalsIgnoreCase(hit.wkn().strip()));
            if (exact != null) return exact;
            numbered = true;
        }
        // "EURO50" looks like a WKN and is a name.
        for (String words : Stream.of(value.name(), value.symbol(), value.name().isEmpty() ? value.wkn() : "").filter(text -> !text.isEmpty()).distinct().toList()) {
            List<Instrument> hits = search.find(words);
            if (hits.isEmpty()) continue;
            Answer signed = value.symbol().isEmpty() ? null : first(hits, hit -> value.symbol().equalsIgnoreCase(hit.symbol().strip()));
            if (signed != null) return signed;
            // A number nobody knows contradicts the name, so the user has a look.
            return new Answer(shortened(hits), !(numbered && !value.name().isEmpty()) && plain(words, hits));
        }
        return Answer.NOTHING;
    }

    private boolean plain(String words, List<Instrument> hits) {
        Instrument best = hits.getFirst();
        if (hits.size() == 1 || search.means(words, best)) return true;
        // "Siemens" is Siemens AG, whatever else has that word in its name; two of the same name leave a doubt.
        return called(words, best) && hits.stream().skip(1).noneMatch(other -> other.type().equals(best.type()) && called(words, other));
    }

    private boolean called(String words, Instrument instrument) {
        return SearchText.sameName(words, instrument.name()) || SearchText.sameName(words, search.name(instrument));
    }

    /** The hits with the one that is meant in front; null when it is not among them. */
    private static Answer first(List<Instrument> hits, Predicate<Instrument> meant) {
        Optional<Instrument> exact = hits.stream().filter(meant).findFirst();
        if (exact.isEmpty()) return null;
        List<Instrument> ordered = new ArrayList<>(hits);
        ordered.remove(exact.get());
        ordered.addFirst(exact.get());
        return new Answer(shortened(ordered), true);
    }

    private static List<Instrument> shortened(List<Instrument> hits) {
        return hits.subList(0, Math.min(HITS, hits.size()));
    }
}
