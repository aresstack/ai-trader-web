package com.aresstack.aitrader.domain.pullback;

import java.time.LocalDate;
import java.util.Objects;

/**
 * What became of a fall the user marked.
 *
 * @param sessions trading days since it was marked
 * @param day      the day of the price it is judged by: the twentieth trading day, before that the newest
 * @param percent  change of the price since then
 * @param market   change of the market in the same time; null when unknown
 */
public record PullbackReview(PullbackMark mark, int sessions, LocalDate day, double percent, Double market) {
    /** After this many trading days one looks what became of it. */
    public static final int AFTER = 20;

    public PullbackReview {
        Objects.requireNonNull(mark, "mark");
    }

    public boolean due() {
        return sessions >= AFTER;
    }
}
