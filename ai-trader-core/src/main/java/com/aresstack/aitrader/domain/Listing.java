package com.aresstack.aitrader.domain;

import java.math.BigDecimal;
import java.util.Objects;

public record Listing(ListingId id, String instrumentId, String exchangeId,
                      String venue, String currency, BigDecimal priceFactor) {
    public Listing {
        Objects.requireNonNull(id, "id");
        Objects.requireNonNull(instrumentId, "instrumentId");
        Objects.requireNonNull(exchangeId, "exchangeId");
        venue = venue == null || venue.trim().isEmpty() ? exchangeId : venue;
        currency = currency == null ? "" : currency;
    }

    @Override public String toString() {
        return venue.isBlank() ? exchangeId : venue;
    }
}
