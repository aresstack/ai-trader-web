package com.aresstack.aitrader.domain.statistics;

/**
 * How much a price fluctuated over its last trading days and how it moved next to the index of its market.
 *
 * @param sessions   trading days of the span
 * @param volatility the fluctuation scaled to a year, as a fraction, by the same measure as {@link VolatilityProfile}
 * @param market     null for an index itself and with too few common days
 */
public record SpanRisk(int sessions, double volatility, MarketBeta market) {
    /** So many days have to be behind a figure before it says something about the days to come. */
    private static final int TELLING = 60;

    /** False for a span so short that a few wild days decide it. */
    public boolean telling() {
        return sessions >= TELLING;
    }
}
