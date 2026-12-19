package com.aresstack.aitrader.domain.livetrading;

/** Lifecycle of one quote request; only {@link #OFFERED} can become tradeable. */
public enum QuoteStatus {
    PENDING,
    OFFERED,
    EXPIRED,
    REJECTED,
    PRICE_CHANGED,
    TIMED_OUT,
    FAILED,
    ACCEPTED
}
