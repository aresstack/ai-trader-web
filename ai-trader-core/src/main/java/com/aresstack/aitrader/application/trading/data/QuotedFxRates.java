package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Exchange rates from the quotes of currency pairs the broker access offers. The pair is looked
 * up through the instrument search ("EUR/USD") and must name exactly the two currencies; the
 * rate is the middle of bid and ask, or the last price when there is no two-sided quote. When
 * only the inverse pair exists, its rate is inverted. Nothing found means no rate, never 1.
 */
public final class QuotedFxRates implements FxSource {
    private static final MathContext PRECISION = new MathContext(12);

    private final InstrumentSearchPort search;
    private final ListingPort listings;
    private final Function<Listing, QuoteSnapshot> quotes;
    private final String source;
    private final DataQuality identity;
    private final Map<String, Optional<Listing>> pairs = new ConcurrentHashMap<>();

    /** @param identity quality of the rate 1 between identical currencies, e.g. live or fixture */
    public QuotedFxRates(InstrumentSearchPort search, ListingPort listings, Function<Listing, QuoteSnapshot> quotes, String source,
                         DataQuality identity) {
        this.search = search;
        this.listings = listings;
        this.quotes = quotes;
        this.source = source;
        this.identity = identity;
    }

    @Override public Sourced<BigDecimal> rate(String baseCurrency, String quoteCurrency) {
        String base = code(baseCurrency);
        String quote = code(quoteCurrency);
        if (base.isEmpty() || quote.isEmpty()) return Sourced.unavailable(source, "Währung fehlt.");
        if (base.equals(quote)) return Sourced.of(BigDecimal.ONE, null, "identische Währung", identity);
        Sourced<BigDecimal> direct = quoted(base, quote);
        if (direct.available()) return direct;
        Sourced<BigDecimal> inverse = quoted(quote, base);
        if (inverse.available() && inverse.value().signum() > 0) {
            return inverse.map(value -> BigDecimal.ONE.divide(value, PRECISION));
        }
        return Sourced.unavailable(source, "Kein Devisenkurs für " + base + "/" + quote + " im Zugang gefunden.");
    }

    private Sourced<BigDecimal> quoted(String base, String quote) {
        Optional<Listing> listing = pairs.get(base + quote);
        if (listing == null) {
            listing = find(base, quote);
            // Remember only a hit: a failed search may succeed after the next login.
            if (listing.isPresent()) pairs.put(base + quote, listing);
        }
        if (listing.isEmpty()) return Sourced.unavailable(source, "");
        QuoteSnapshot snapshot = quotes.apply(listing.get());
        if (snapshot.bid().available() && snapshot.ask().available()) {
            BigDecimal middle = snapshot.bid().value().add(snapshot.ask().value()).divide(BigDecimal.valueOf(2), PRECISION);
            Sourced<BigDecimal> weaker = snapshot.bid().quality().fresh() ? snapshot.ask() : snapshot.bid();
            return weaker.map(ignored -> middle);
        }
        return snapshot.last();
    }

    private Optional<Listing> find(String base, String quote) {
        try {
            for (String query : List.of(base + "/" + quote, base + quote)) {
                List<Instrument> hits = search.search(query).stream().filter(hit -> pair(hit, base, quote)).toList();
                if (hits.size() != 1) continue;
                List<Listing> found = listings.findListings(hits.get(0));
                if (!found.isEmpty()) return Optional.of(found.get(0));
            }
        } catch (RuntimeException failure) {
            // No rate rather than a guessed one.
        }
        return Optional.empty();
    }

    private static boolean pair(Instrument instrument, String base, String quote) {
        String wanted = base + quote;
        return letters(instrument.symbol()).equals(wanted) || letters(instrument.name()).equals(wanted);
    }

    private static String letters(String text) {
        return text == null ? "" : text.toUpperCase(Locale.ROOT).replaceAll("[^A-Z]", "");
    }

    private static String code(String currency) {
        return currency == null ? "" : currency.strip().toUpperCase(Locale.ROOT);
    }
}
