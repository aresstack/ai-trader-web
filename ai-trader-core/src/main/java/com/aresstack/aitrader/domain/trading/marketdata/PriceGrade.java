package com.aresstack.aitrader.domain.trading.marketdata;

/** How good one source is, best first. */
public enum PriceGrade {
    /** Somebody trades at it right now. */
    TRADABLE_LIVE,
    /** Right now, but nobody trades at it. */
    LIVE_INDICATIVE,
    /** Calculated from the price of a product. */
    DERIVED,
    DELAYED,
    STALE,
    IMPLAUSIBLE,
    UNAVAILABLE
}
