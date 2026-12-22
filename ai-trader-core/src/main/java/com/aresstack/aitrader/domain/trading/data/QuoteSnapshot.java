package com.aresstack.aitrader.domain.trading.data;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.trading.Sourced;

import java.math.BigDecimal;
import java.util.Objects;
import java.util.Optional;

/**
 * Bid, ask and last of one listing, each with its own provenance. Buys are planned at the ask and
 * sales at the bid; a model value never appears here.
 */
public record QuoteSnapshot(Listing listing, Sourced<BigDecimal> bid, Sourced<BigDecimal> ask, Sourced<BigDecimal> last,
                            Sourced<BigDecimal> bidSize, Sourced<BigDecimal> askSize) {
    public QuoteSnapshot {
        Objects.requireNonNull(listing, "listing");
        bid = orMissing(bid);
        ask = orMissing(ask);
        last = orMissing(last);
        bidSize = orMissing(bidSize);
        askSize = orMissing(askSize);
    }

    private static Sourced<BigDecimal> orMissing(Sourced<BigDecimal> value) {
        return value == null ? Sourced.unavailable("", "Nicht geliefert.") : value;
    }

    public static QuoteSnapshot unavailable(Listing listing, String reason) {
        Sourced<BigDecimal> missing = Sourced.unavailable("", reason);
        return new QuoteSnapshot(listing, missing, missing, missing, missing, missing);
    }

    /** Ask minus bid in the listing currency; empty unless both are known. */
    public Optional<BigDecimal> spread() {
        return bid.known().flatMap(b -> ask.known().map(a -> a.subtract(b)));
    }

    /** Whether both sides are fresh enough to carry a new draft. */
    public boolean tradable() {
        return bid.fresh().isPresent() && ask.fresh().isPresent();
    }
}
