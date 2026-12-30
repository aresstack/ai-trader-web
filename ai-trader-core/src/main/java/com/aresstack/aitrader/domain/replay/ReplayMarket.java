package com.aresstack.aitrader.domain.replay;

/**
 * What the other shares did at the same time, on average.
 *
 * @param before change over the 20 trading days up to the day asked about, in percent
 * @param after  change from there to the last day of the case, in percent
 * @param shares how many shares the average is made of
 */
public record ReplayMarket(double before, double after, int shares) {
}
