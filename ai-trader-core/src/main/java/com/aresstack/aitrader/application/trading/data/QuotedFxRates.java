package com.aresstack.aitrader.application.trading.data;

import com.aresstack.aitrader.application.port.InstrumentSearchPort;
import com.aresstack.aitrader.application.port.ListingPort;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.DataQuality;
import com.aresstack.aitrader.domain.trading.Sourced;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

/**
 * Exchange rates from the quotes of currency pairs the broker access offers. The pair is looked
 * up through the instrument search ("EUR/USD") and must name exactly the two currencies; the
 * rate is the middle of bid and ask, or the last price when there is no two-sided quote. A pair
 * listed at several venues is read at the first one that has a price. When only the inverse pair
 * exists, its rate is inverted. Nothing found means no rate, never 1.
 */
public final class QuotedFxRates implements FxSource {
    private static final MathContext PRECISION = new MathContext(12);
    /** Venues asked for a price at most; more would only cost the access work. */
    private static final int MOST_VENUES = 6;

    private final InstrumentSearchPort search;
    private final ListingPort listings;
    private final Function<Listing, QuoteSnapshot> quotes;
    private final String source;
    private final DataQuality identity;
    private final Map<String, Listing> pairs = new ConcurrentHashMap<>();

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
        Listing known = pairs.get(base + quote);
        if (known != null) return read(known);
        Sourced<BigDecimal> last = Sourced.unavailable(source, "");
        for (Listing listing : FxPairLookup.look(search, listings::findListings, base, quote).listings().stream().limit(MOST_VENUES).toList()) {
            last = read(listing);
            if (!last.available()) continue;
            // Remember only a hit: a failed search may succeed after the next login.
            pairs.put(base + quote, listing);
            return last;
        }
        return last;
    }

    private Sourced<BigDecimal> read(Listing listing) {
        QuoteSnapshot snapshot = quotes.apply(listing);
        if (snapshot.bid().available() && snapshot.ask().available()) {
            BigDecimal middle = snapshot.bid().value().add(snapshot.ask().value()).divide(BigDecimal.valueOf(2), PRECISION);
            Sourced<BigDecimal> weaker = snapshot.bid().quality().fresh() ? snapshot.ask() : snapshot.bid();
            return weaker.map(ignored -> middle);
        }
        return snapshot.last();
    }

    private static String code(String currency) {
        return currency == null ? "" : currency.strip().toUpperCase(Locale.ROOT);
    }
}
