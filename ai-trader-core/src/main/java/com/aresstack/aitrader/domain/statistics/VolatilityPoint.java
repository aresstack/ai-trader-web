package com.aresstack.aitrader.domain.statistics;

import java.time.LocalDate;
import java.util.Objects;

/** The yearly fluctuation as it stood on one day, as a fraction. */
public record VolatilityPoint(LocalDate day, double volatility) {
    public VolatilityPoint {
        Objects.requireNonNull(day, "day");
    }
}
