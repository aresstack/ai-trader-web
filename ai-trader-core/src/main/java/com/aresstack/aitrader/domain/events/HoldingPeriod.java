package com.aresstack.aitrader.domain.events;

import java.time.Instant;
import java.util.Objects;

/**
 * A planned holding period including the nights in between. The exit may be one instant, a span
 * ("some time that evening") or open.
 *
 * @param entry        when the position is or was opened
 * @param exitEarliest earliest planned exit; null when open
 * @param exitLatest   latest planned exit; null when open
 */
public record HoldingPeriod(Instant entry, Instant exitEarliest, Instant exitLatest) {
    public HoldingPeriod {
        Objects.requireNonNull(entry, "entry");
        if (exitEarliest == null && exitLatest != null) exitEarliest = exitLatest;
        if (exitEarliest != null && exitEarliest.isBefore(entry)) throw new IllegalArgumentException("exit before entry");
        if (exitLatest != null && exitLatest.isBefore(exitEarliest)) throw new IllegalArgumentException("latest exit before earliest exit");
    }

    /** Entry and one planned exit instant. */
    public static HoldingPeriod until(Instant entry, Instant exit) {
        return new HoldingPeriod(entry, Objects.requireNonNull(exit, "exit"), exit);
    }

    /** Entry and an exit somewhere in a span. */
    public static HoldingPeriod exitBetween(Instant entry, Instant exitEarliest, Instant exitLatest) {
        return new HoldingPeriod(entry, Objects.requireNonNull(exitEarliest, "exitEarliest"), Objects.requireNonNull(exitLatest, "exitLatest"));
    }

    /** Entry without a planned exit. */
    public static HoldingPeriod open(Instant entry) {
        return new HoldingPeriod(entry, null, null);
    }

    public boolean exitPlanned() {
        return exitLatest != null;
    }

    public boolean exitExact() {
        return exitLatest != null && exitLatest.equals(exitEarliest);
    }
}
