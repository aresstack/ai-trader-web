package com.aresstack.aitrader.domain.livetrading;

import com.aresstack.aitrader.domain.Listing;
import com.aresstack.aitrader.domain.OrderDraft;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.Objects;

/**
 * Non-binding request for a price. It never creates an order; limit, stop and validity of the
 * originating order draft are irrelevant for it.
 */
public record QuoteRequest(Listing listing, OrderDraft.Side side, BigDecimal quantity,
                           QuotePartner partner, Instant requestedAt) {
    public QuoteRequest {
        Objects.requireNonNull(listing, "listing");
        Objects.requireNonNull(side, "side");
        Objects.requireNonNull(partner, "partner");
        Objects.requireNonNull(requestedAt, "requestedAt");
        if (quantity == null || quantity.signum() <= 0) throw new IllegalArgumentException("quantity must be positive.");
    }

    /** Take listing, side and quantity from the existing order draft model. */
    public static QuoteRequest of(OrderDraft draft, QuotePartner partner, Instant requestedAt) {
        Objects.requireNonNull(draft, "draft");
        return new QuoteRequest(draft.listing(), draft.side(), draft.quantity(), partner, requestedAt);
    }
}
