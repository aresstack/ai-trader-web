package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.function.Function;

/**
 * Finds the currency pair a broker access offers through its instrument search. A pair with a securities
 * number known in Germany is asked for by that number first: a search for "EUR/USD" answers with every
 * certificate on the pair, while the number names the pair itself. Then the usual spellings are tried. A hit
 * counts only when its number or its whole name is the pair: a rate of the wrong pair would be worse than
 * none. What was asked and what came back is kept as a report, so a missing rate can be explained.
 */
public final class FxPairLookup {
    /** German securities number (WKN) and ISIN of the spot pair. */
    private record Numbers(String wkn, String isin) {
    }

    private static final Map<String, Numbers> KNOWN = Map.of("EURUSD", new Numbers("965275", "EU0009652759"));
    /** How a pair is called in the access before its two currencies: "FX Cross Rate EUR/USD". Letters only. */
    private static final String CROSS_RATE = "FXCROSSRATE";
    /** Full names in use for a pair, letters only. */
    private static final Map<String, Set<String>> NAMES = Map.of("EURUSD", Set.of("EUROUSDOLLAR", "EUROUSDOLLAREURUSD", "EURUSDEUROUSDOLLAR",
            "EURUSDSPOT", "EURUSDKASSA", "EUROUSD", "EURODOLLAR"));

    /**
     * @param listings every listing of the pair, in the access's order; empty when the pair was not found
     * @param report   one line per search: what was asked, how many hits came and the first of them
     */
    public record Result(List<Listing> listings, List<String> report) {
        public Optional<Listing> first() {
            return listings.isEmpty() ? Optional.empty() : Optional.of(listings.get(0));
        }
    }

    private FxPairLookup() {
    }

    /**
     * @param search   the instrument search of the access
     * @param listings the listings of an instrument, e.g. {@code ListingPort::findListings}
     * @return the first listing of the pair; empty when the access has no such pair or the search failed
     */
    public static Optional<Listing> find(InstrumentSearchPort search, Function<Instrument, List<Listing>> listings,
                                         String base, String quote) {
        return look(search, listings, base, quote).first();
    }

    /** As {@link #find}, with all listings of the pair and the report of the searches. */
    public static Result look(InstrumentSearchPort search, Function<Instrument, List<Listing>> listings, String base, String quote) {
        String wanted = letters(base) + letters(quote);
        Numbers numbers = KNOWN.get(wanted);
        List<String> queries = new ArrayList<>();
        if (numbers != null) queries.addAll(List.of(numbers.wkn(), numbers.isin()));
        queries.addAll(List.of(base + "/" + quote, base + quote));
        List<String> report = new ArrayList<>();
        for (String query : queries) {
            List<Instrument> hits;
            try {
                hits = search.search(query);
            } catch (RuntimeException failure) {
                report.add("Suche „" + query + "“: " + (failure.getMessage() == null ? failure.getClass().getSimpleName() : failure.getMessage()));
                continue;
            }
            List<Instrument> pairs = hits.stream().filter(hit -> pair(hit, wanted, numbers)).toList();
            StringBuilder line = new StringBuilder("Suche „").append(query).append("“: ").append(hits.size()).append(" Treffer, davon ")
                    .append(pairs.size()).append(" das Paar");
            hits.stream().limit(6).forEach(hit -> line.append("; ").append(describe(hit)));
            report.add(line.toString());
            for (Instrument instrument : pairs) {
                try {
                    List<Listing> found = listings.apply(instrument);
                    if (!found.isEmpty()) return new Result(List.copyOf(found), report);
                    report.add(describe(instrument) + ": kein Handelsplatz");
                } catch (RuntimeException failure) {
                    report.add(describe(instrument) + ": Handelsplätze nicht lesbar");
                }
            }
        }
        return new Result(List.of(), report);
    }

    private static boolean pair(Instrument instrument, String wanted, Numbers numbers) {
        if (numbers != null && (numbers.wkn().equalsIgnoreCase(instrument.wkn().strip()) || numbers.isin().equalsIgnoreCase(instrument.isin().strip()))) {
            return true;
        }
        String name = letters(instrument.name());
        return letters(instrument.symbol()).equals(wanted) || name.equals(wanted) || name.equals(CROSS_RATE + wanted)
                || NAMES.getOrDefault(wanted, Set.of()).contains(name);
    }

    private static String describe(Instrument instrument) {
        return instrument.name() + " (" + String.join(", ", List.of("Symbol " + text(instrument.symbol()), "WKN " + text(instrument.wkn()),
                "ISIN " + text(instrument.isin()), text(instrument.type()))) + ")";
    }

    private static String text(String value) {
        return value == null || value.isBlank() ? "–" : value.strip();
    }

    private static String letters(String text) {
        return text == null ? "" : text.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }
}
