package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.Objects;

/**
 * One trading day of a stock's chart.
 *
 * @param average200 average close of the last 200 trading days up to this one; NaN while there are too few
 * @param volume     traded units; 0 when unknown
 */
public record PullbackDay(LocalDate day, double open, double high, double low, double close, double volume, double average200) {
    public PullbackDay {
        Objects.requireNonNull(day, "day");
    }
}
