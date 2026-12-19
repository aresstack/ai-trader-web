package com.aresstack.aitrader.domain.livetrading;

import java.util.Objects;

/** Broker answer to a binding quote acceptance. */
public sealed interface AcceptanceResult {
    record Accepted(String orderId) implements AcceptanceResult {
        public Accepted { Objects.requireNonNull(orderId, "orderId"); }
    }

    /** The partner moved the price; the new quote is shown but must be requested again. */
    record PriceChanged(TradeQuote newQuote) implements AcceptanceResult {
        public PriceChanged { Objects.requireNonNull(newQuote, "newQuote"); }
    }

    record Expired() implements AcceptanceResult { }

    record Rejected(String reason) implements AcceptanceResult {
        public Rejected { reason = reason == null || reason.isBlank() ? "Annahme abgelehnt." : reason; }
    }
}
