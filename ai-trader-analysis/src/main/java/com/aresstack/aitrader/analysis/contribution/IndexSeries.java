package com.aresstack.aitrader.analysis.contribution;

import java.time.Duration;
import java.time.Instant;
import java.util.Objects;

/**
 * The observed index, loaded independently of its members: one close per column.
 *
 * @param times  start of each column (candle), strictly increasing
 * @param closes closing level per column; {@code NaN} where the index has no level
 * @param period nominal length of a column, to tell a session gap from the next candle
 */
public record IndexSeries(Instant[] times, double[] closes, Duration period) {
    public IndexSeries {
        Objects.requireNonNull(times, "times");
        Objects.requireNonNull(closes, "closes");
        Objects.requireNonNull(period, "period");
        if (times.length != closes.length) throw new IllegalArgumentException("Times and closes differ in length.");
    }

    public int size() {
        return times.length;
    }
}
