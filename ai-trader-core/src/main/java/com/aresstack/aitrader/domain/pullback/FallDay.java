package com.aresstack.aitrader.domain.pullback;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * A trading day that carries a good part of a fall. What was published from the close of the day
 * before until the close of this one can have caused it.
 *
 * @param percent change of that day
 * @param from    close of the trading day before
 * @param until   close of this trading day
 */
public record FallDay(LocalDate day, double percent, Instant from, Instant until) {
    public FallDay {
        Objects.requireNonNull(day, "day");
        Objects.requireNonNull(from, "from");
        Objects.requireNonNull(until, "until");
    }
}
