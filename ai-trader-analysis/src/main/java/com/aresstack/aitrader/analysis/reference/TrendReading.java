package com.aresstack.aitrader.analysis.reference;

import com.aresstack.aitrader.domain.evidence.Situation;

import java.time.LocalDate;

/**
 * Where a price is heading over one length of time.
 *
 * @param trend    {@code ANY} while the history is too short to tell
 * @param price    the price it is about
 * @param average  the average it is measured against, with this price as the newest close; NaN while it is not known
 * @param rising   whether that average is higher than some days before
 * @param sessions for how many trading days in a row this has been so, the price's own day included
 * @param since    the first of them
 * @param longer   whether it was so already when the known prices begin
 * @param known    how many trading days are known
 */
public record TrendReading(TrendHorizon horizon, Situation.Trend trend, double price, double average, boolean rising, int sessions,
                           LocalDate since, boolean longer, int known) {
    public boolean isKnown() {
        return trend != Situation.Trend.ANY;
    }

    /** How far the price is above the average, in percent; negative below it. */
    public double distance() {
        return (price / average - 1) * 100;
    }
}
