package com.aresstack.aitrader.domain.livetrading;

import java.util.Objects;

/** Broker answer to a quote request. A missing answer is mapped to a timeout by the use case. */
public sealed interface QuoteResponse {
    record Offered(TradeQuote quote) implements QuoteResponse {
        public Offered { Objects.requireNonNull(quote, "quote"); }
    }

    record Rejected(String reason) implements QuoteResponse {
        public Rejected { reason = reason == null || reason.isBlank() ? "Preisanfrage abgelehnt." : reason; }
    }
}
