package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.function.Function;

/**
 * Finds the currency pair a broker access offers. The pair is looked up through the instrument search
 * ("EUR/USD", then "EURUSD") and counts only when exactly one hit names exactly the two currencies: a
 * rate of the wrong pair would be worse than none.
 */
public final class FxPairLookup {
    private FxPairLookup() {
    }

    /**
     * @param search   the instrument search of the access
     * @param listings the listings of an instrument, e.g. {@code ListingPort::findListings}
     * @return the first listing of the pair; empty when the access has no such pair or the search failed
     */
    public static Optional<Listing> find(InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                                         String base, String quote) {
        String wanted = letters(base) + letters(quote);
        try {
            for (String query : List.of(base + "/" + quote, base + quote)) {
                List<Instrument> hits = search.search(query).stream().filter(hit -> pair(hit, wanted)).toList();
                if (hits.size() != 1) continue;
                List<Listing> found = listings.apply(hits.get(0));
                if (!found.isEmpty()) return Optional.of(found.get(0));
            }
        } catch (RuntimeException failure) {
            // No rate rather than a guessed one.
        }
        return Optional.empty();
    }

    private static boolean pair(Instrument instrument, String wanted) {
        return letters(instrument.symbol()).equals(wanted) || letters(instrument.name()).equals(wanted);
    }

    private static String letters(String text) {
        return text == null ? "" : text.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }
}
