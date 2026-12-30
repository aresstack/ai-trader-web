package com.aresstack.aitrader.application.tools.data;

import com.aresstack.aitrader.application.MarketOverview;
import com.aresstack.aitrader.application.research.history.HomeMarket;
import com.aresstack.aitrader.application.workspace.ListingPreference;
import com.aresstack.aitrader.domain.Instrument;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Instant;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The running price of a security: at its home market first, where the volume and the strikes of the products are. */
final class LivePrices {
    static final String POINTS = "Punkte";

    /** @param time when it was made; null when the provider does not say */
    record Live(Listing listing, BigDecimal value, String currency, Instant time) {
    }

    private final MarketOverview market;
    private final ListingPreference preference;

    LivePrices(MarketOverview market, ListingPreference preference) {
        this.market = market;
        this.preference = preference;
    }

    /**
     * The venue whose prices count. Blocking.
     *
     * @param currency only venues that trade in it; empty for the home market, and where the user trades without one
     */
    Optional<Listing> listing(Instrument instrument, String currency) {
        List<Listing> listings = market.listings(instrument).stream()
                .filter(listing -> currency.isEmpty() || unit(listing.currency()).equalsIgnoreCase(unit(currency))).toList();
        Optional<Listing> home = instrument.isin().startsWith("US") ? HomeMarket.US.choose(listings) : Optional.empty();
        return home.isPresent() ? home : preference.choose(instrument, listings);
    }

    /** Blocking; empty while nobody quotes it. */
    Optional<Live> price(Listing listing) {
        MarketDataSnapshot now = market.marketData(listing);
        Instant time = now.last().filter(LivePrices::priced).or(() -> now.bid().filter(LivePrices::priced)).map(MarketDataSnapshot.Quote::time).orElse(null);
        return value(now).map(value -> new Live(listing, value, unit(listing.currency()), time));
    }

    /** The last price; without one the middle of bid and ask, or the one of them there is. */
    static Optional<BigDecimal> value(MarketDataSnapshot now) {
        Optional<MarketDataSnapshot.Quote> bid = now.bid().filter(LivePrices::priced), ask = now.ask().filter(LivePrices::priced);
        return now.last().filter(LivePrices::priced).map(MarketDataSnapshot.Quote::price).or(() -> bid.isPresent() && ask.isPresent()
                ? Optional.of(bid.get().price().add(ask.get().price()).divide(BigDecimal.TWO, MathContext.DECIMAL32)) : bid.or(() -> ask).map(MarketDataSnapshot.Quote::price));
    }

    /** After hours a venue may state 0 for an order without a limit; that is no price. */
    static boolean priced(MarketDataSnapshot.Quote quote) {
        return quote.price().signum() > 0;
    }

    /** Indexes are quoted in points, whatever short word the provider has for it. */
    static String unit(String currency) {
        return currency.toUpperCase(Locale.ROOT).startsWith("PKT") ? POINTS : currency;
    }
}
