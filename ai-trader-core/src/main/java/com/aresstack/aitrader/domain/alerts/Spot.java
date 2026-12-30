package com.aresstack.aitrader.domain.alerts;

import com.aresstack.aitrader.domain.MarketDataSnapshot;

import java.math.BigDecimal;
import java.math.MathContext;
import java.time.Duration;
import java.time.Instant;
import java.util.Optional;

/**
 * The price an alarm looks at, with what else the venue says about the day.
 *
 * @param price         last trade, or the bid where nobody has traded for a while
 * @param time          when it was made
 * @param bid           true when it is the bid
 * @param previousClose close of the day before, or null
 * @param open          first price of the day, or null
 * @param high          highest price of the day, or null
 * @param low           lowest price of the day, or null
 * @param dayVolume     traded pieces today, or null
 */
public record Spot(BigDecimal price, Instant time, boolean bid, BigDecimal previousClose, BigDecimal open, BigDecimal high,
                   BigDecimal low, BigDecimal dayVolume) {
    /** A trade this much older than the bid says less than the bid; that is the rule for derivatives. */
    static final Duration OLD_TRADE = Duration.ofMinutes(10);

    /** A bare price, e.g. from a candle. */
    public static Spot of(BigDecimal price, Instant time) {
        return new Spot(price, time, false, null, null, null, null, null);
    }

    /** Empty when the venue names neither a trade nor a bid. */
    public static Optional<Spot> of(MarketDataSnapshot snapshot) {
        MarketDataSnapshot.Quote last = snapshot.last().filter(quote -> quote.price().signum() > 0).orElse(null);
        MarketDataSnapshot.Quote bid = snapshot.bid().filter(quote -> quote.price().signum() > 0).orElse(null);
        boolean old = last != null && bid != null && last.time() != null && bid.time() != null
                && Duration.between(last.time(), bid.time()).compareTo(OLD_TRADE) > 0;
        MarketDataSnapshot.Quote taken = last == null || old ? bid : last;
        if (taken == null) return Optional.empty();
        return Optional.of(new Spot(taken.price(), taken.time() == null ? snapshot.receivedAt() : taken.time(), taken == bid,
                snapshot.previousClose().orElse(null), snapshot.open().orElse(null), snapshot.high().orElse(null),
                snapshot.low().orElse(null), snapshot.dayVolume().orElse(null)));
    }

    /** The same day with the price standing elsewhere. */
    public Spot at(BigDecimal other) {
        return new Spot(other, time, false, previousClose, open, high, low, dayVolume);
    }

    /** Change against the previous close in percent; empty without one. */
    public Optional<BigDecimal> dayChange() {
        return changeSince(previousClose);
    }

    /** Change against another price in percent. */
    public Optional<BigDecimal> changeSince(BigDecimal reference) {
        if (reference == null || reference.signum() <= 0) return Optional.empty();
        return Optional.of(price.subtract(reference).multiply(BigDecimal.valueOf(100)).divide(reference, MathContext.DECIMAL64));
    }
}
