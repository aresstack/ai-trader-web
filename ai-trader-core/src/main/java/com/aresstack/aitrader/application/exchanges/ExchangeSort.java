package com.aresstack.aitrader.application.exchanges;

/**
 * Sort keys of the venue comparison. Price keys are currency-bound: rows are grouped by currency
 * first, so prices in different currencies are never ranked against each other without conversion.
 */
public enum ExchangeSort {
    VENUE(false),
    CURRENCY(false),
    FRESHNESS(false),
    BID(true),
    ASK(true),
    LAST(true),
    SPREAD(true),
    /** Relative spread is a ratio and compares across currencies. */
    SPREAD_PERCENT(false);

    private final boolean currencyBound;

    ExchangeSort(boolean currencyBound) {
        this.currencyBound = currencyBound;
    }

    public boolean currencyBound() {
        return currencyBound;
    }
}
