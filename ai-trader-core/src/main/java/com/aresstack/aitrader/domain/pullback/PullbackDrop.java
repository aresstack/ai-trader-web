package com.aresstack.aitrader.domain.pullback;

import java.time.Instant;
import java.time.LocalDate;
import java.util.Objects;

/**
 * How far a price has come down.
 *
 * @param percent      the change in percent, negative for a fall
 * @param price        the newest price
 * @param priceAt      time of that price while it is a running one; null for the close of a day
 * @param before       the price the fall is measured against
 * @param since        trading day of that price
 * @param until        trading day of the newest price
 * @param worstDay     the day of the span with the largest loss; it stands for this fall
 * @param worstPercent the change of that day in percent
 */
public record PullbackDrop(double percent, double price, Instant priceAt, double before, LocalDate since, LocalDate until,
                           LocalDate worstDay, double worstPercent) {
    /** The smallest fall that can be seen, with one decimal. */
    public static final double LEAST = -0.05;

    public PullbackDrop {
        Objects.requireNonNull(since, "since");
        Objects.requireNonNull(until, "until");
        worstDay = worstDay == null ? until : worstDay;
    }

    /** Whether the price is lower at all. */
    public boolean fell() {
        return percent <= LEAST;
    }

    /** Whether the price is still moving in today's trading. */
    public boolean running() {
        return priceAt != null;
    }
}
