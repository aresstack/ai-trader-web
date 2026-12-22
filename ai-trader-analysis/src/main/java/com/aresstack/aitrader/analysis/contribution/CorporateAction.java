package com.aresstack.aitrader.analysis.contribution;

import java.time.Instant;
import java.util.Objects;

/**
 * A split or a distribution of a member inside the series.
 *
 * @param at     first instant at which the price reflects the action (ex date)
 * @param amount SPLIT: new shares per old share (2 for a 2:1 split); DISTRIBUTION: amount per share
 */
public record CorporateAction(String memberId, Kind kind, Instant at, double amount) {
    public enum Kind { SPLIT, DISTRIBUTION }

    public CorporateAction {
        Objects.requireNonNull(memberId, "memberId");
        Objects.requireNonNull(kind, "kind");
        Objects.requireNonNull(at, "at");
        if (!(amount > 0)) throw new IllegalArgumentException("Amount must be positive.");
    }
}
