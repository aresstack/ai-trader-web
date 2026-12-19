package com.aresstack.aitrader.analysis.timeframe;

import java.time.Duration;
import java.time.Instant;

/**
 * How much of a timeframe's nominal span the delivered history actually covers. The axis is
 * anchored to the nominal span, so missing history shows as an empty stretch on the left
 * instead of stretching the available candles over the full width.
 *
 * @param nominalStart where the axis begins; equals {@code first} when the history is complete
 * @param first        time of the first delivered candle
 * @param last         time of the last delivered candle, the right edge of the axis
 */
public record TimeframeCoverage(Instant nominalStart, Instant first, Instant last) {
    /** True when the delivered history reaches back to the nominal start. */
    public boolean complete() {
        return nominalStart.equals(first);
    }

    /** Fraction of the width the delivered candles occupy, 1 for a complete history. */
    public double fraction() {
        if (complete()) return 1;
        long span = last.toEpochMilli() - nominalStart.toEpochMilli();
        if (span <= 0) return 1;
        return Math.max(0, Math.min(1, (double) (last.toEpochMilli() - first.toEpochMilli()) / span));
    }

    /** Relative position where the first delivered candle sits: 0 for a complete history. */
    public double offset() {
        return 1 - fraction();
    }

    /** The history that is missing before the first candle. */
    public Duration missing() {
        return Duration.between(nominalStart, first);
    }

    /** Relative position of an instant inside the empty stretch, proportional to time. */
    public double leadX(Instant time) {
        long lead = first.toEpochMilli() - nominalStart.toEpochMilli();
        if (lead <= 0) return 0;
        double ratio = (double) (time.toEpochMilli() - nominalStart.toEpochMilli()) / lead;
        return Math.max(0, Math.min(1, ratio)) * offset();
    }
}
