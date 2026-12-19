package com.aresstack.aitrader.domain.livetrading;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Price offered by a trading partner. {@code validUntil} is the validity confirmed by the
 * broker; a quote without confirmed validity is never tradeable.
 */
public record TradeQuote(String quoteId, QuotePartner partner, BigDecimal price, String currency,
                         BigDecimal quantity, Instant receivedAt, Instant validUntil) {
    public TradeQuote {
        Objects.requireNonNull(quoteId, "quoteId");
        Objects.requireNonNull(partner, "partner");
        Objects.requireNonNull(receivedAt, "receivedAt");
        if (price == null || price.signum() <= 0) throw new IllegalArgumentException("price must be positive.");
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("quantity must be positive.");
        currency = currency == null ? "" : currency;
    }

    public boolean validAt(Instant now) {
        return validUntil != null && now.isBefore(validUntil);
    }
}
