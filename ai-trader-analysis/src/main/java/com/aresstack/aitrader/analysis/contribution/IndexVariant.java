package com.aresstack.aitrader.analysis.contribution;

/** How an index treats distributions; the same members give different contributions on an ex date. */
public enum IndexVariant {
    /** Price index: a distribution lowers the price and with it the index. */
    PRICE,
    /** Performance (total return) index: a distribution is reinvested and does not lower the index. */
    PERFORMANCE
}
