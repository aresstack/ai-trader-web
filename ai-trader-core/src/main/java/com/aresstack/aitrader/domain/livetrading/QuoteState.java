package com.aresstack.aitrader.domain.livetrading;

import java.time.Instant;
import java.util.Objects;
import java.util.Optional;

/**
 * Immutable state of one quote request. {@code quote} is the last price received, kept for
 * display even when it can no longer be traded.
 */
public record QuoteState(QuoteRequest request, QuoteStatus status, Optional<TradeQuote> quote, String message) {
    public QuoteState {
        Objects.requireNonNull(request, "request");
        Objects.requireNonNull(status, "status");
        quote = quote == null ? Optional.empty() : quote;
        message = message == null ? "" : message;
        if (status == QuoteStatus.OFFERED && quote.isEmpty()) {
            throw new IllegalArgumentException("An offered state needs a quote.");
        }
    }

    public static QuoteState pending(QuoteRequest request) {
        return new QuoteState(request, QuoteStatus.PENDING, Optional.empty(), "");
    }

    /** Tradeable only while offered, confirmed valid and matching the requested quantity. */
    public boolean tradeableAt(Instant now) {
        return status == QuoteStatus.OFFERED
                && quote.filter(value -> value.validAt(now))
                        .filter(value -> value.quantity().compareTo(request.quantity()) == 0)
                        .isPresent();
    }

    /** A new request is possible once this one has ended without a trade. */
    public boolean canRequestAgain() {
        return status != QuoteStatus.PENDING && status != QuoteStatus.ACCEPTED;
    }

    public QuoteState with(QuoteStatus newStatus, String newMessage) {
        return new QuoteState(request, newStatus, quote, newMessage);
    }

    public QuoteState with(QuoteStatus newStatus, TradeQuote newQuote, String newMessage) {
        return new QuoteState(request, newStatus, Optional.ofNullable(newQuote), newMessage);
    }
}
