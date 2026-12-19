package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * One single trade as delivered by the provider: time, price and, where supplied, size.
 *
 * <p>The provider supplies no trade id and no aggressor side. Two trades with the same time,
 * price and size are therefore two trades, never a duplicate.
 */
public record TradeTick(Instant time, BigDecimal price, BigDecimal size) {
    public TradeTick {
        Objects.requireNonNull(time, "time");
        Objects.requireNonNull(price, "price");
    }

    public Optional<BigDecimal> sizeIfKnown() {
        return Optional.ofNullable(size);
    }
}
