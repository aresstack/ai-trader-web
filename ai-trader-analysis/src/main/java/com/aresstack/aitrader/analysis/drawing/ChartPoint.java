package com.aresstack.aitrader.analysis.drawing;

import java.time.Instant;
import java.util.Objects;

/**
 * Anchor of a drawing in business coordinates: a point in time and a price.
 *
 * <p>Drawings never store screen coordinates, so they stay in place when the chart zooms,
 * pans, changes its interval or is reloaded.
 */
public record ChartPoint(Instant time, double price) {
    public ChartPoint {
        Objects.requireNonNull(time, "time");
        if (!Double.isFinite(price)) throw new IllegalArgumentException("Price must be finite.");
    }

    public ChartPoint withPrice(double value) {
        return new ChartPoint(time, value);
    }

    public ChartPoint withTime(Instant value) {
        return new ChartPoint(value, price);
    }
}
