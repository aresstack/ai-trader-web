package com.aresstack.aitrader.application.finder;

import com.aresstack.aitrader.application.finder.FittingProducts.Picked;
import com.aresstack.aitrader.application.trading.data.TradingData;
import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.currency.CurrencyUnit;
import com.aresstack.aitrader.domain.trading.data.QuoteSnapshot;
import com.aresstack.aitrader.domain.trading.derivative.DerivativeTerms;

import java.math.BigDecimal;
import java.time.Clock;
import java.util.Optional;

/** What a product costs at the broker right now, for one that was picked some time ago. Blocks. */
final class ProductQuotes {
    /** Venues asked at most; the issuer makes the price at every one of them. */
    private static final int VENUES = 3;

    private final TradingData data;
    private final Clock clock;

    ProductQuotes(TradingData data, Clock clock) {
        this.data = data;
        this.clock = clock;
    }

    /** The product with its present prices, otherwise with those it was picked with; empty when there are none at all. */
    Optional<Picked> now(Picked product) {
        Optional<Picked> now;
        try {
            now = quoted(product);
        } catch (RuntimeException offline) {
            now = Optional.empty();
        }
        return now.or(() -> Optional.of(product).filter(known -> usable(known.bid(), known.ask())));
    }

    private Optional<Picked> quoted(Picked product) {
        DerivativeTerms terms = product.terms();
        for (Listing listing : data.listings(terms.product()).stream().limit(VENUES).toList()) {
            boolean own = terms.settlementCurrency().isBlank() || CurrencyUnit.of(listing.currency()).filter(unit -> unit.perUnit() == 1 && unit.currency().equals(terms.settlementCurrency())).isPresent();
            if (!own) continue;
            QuoteSnapshot quote = data.quote(listing);
            BigDecimal bid = quote.bid().fresh().orElse(null), ask = quote.ask().fresh().orElse(null);
            if (usable(bid, ask)) return Optional.of(new Picked(terms, bid, ask, product.page(), clock.instant()));
        }
        return Optional.empty();
    }

    /** Whether somebody can buy it and sell it again. */
    private static boolean usable(BigDecimal bid, BigDecimal ask) {
        return bid != null && ask != null && bid.signum() > 0 && ask.compareTo(bid) >= 0;
    }
}
