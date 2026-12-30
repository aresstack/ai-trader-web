package com.aresstack.aitrader.domain.school;

import java.math.BigDecimal;

/**
 * How strongly a warrant or a knock-out follows its underlying.
 *
 * @param simple how much more of the underlying one moves with the same money
 * @param omega  by how many percent the paper changes when the underlying moves by one percent
 */
public record Leverage(BigDecimal simple, BigDecimal omega) {
    /**
     * @param underlying price of the underlying, in the currency of the paper
     * @param paper      price of the paper
     * @param ratio      how much of the underlying one paper stands for, e.g. 0.1
     * @param delta      by how much the paper follows a small move, between 0 and 1; 1 for a knock-out
     */
    public static Leverage of(BigDecimal underlying, BigDecimal paper, BigDecimal ratio, BigDecimal delta) {
        Sums.positive(underlying, "Der Kurs des Basiswerts");
        Sums.positive(paper, "Der Kurs des Papiers");
        Sums.positive(ratio, "Das Bezugsverhältnis");
        BigDecimal follows = delta.abs();
        if (follows.signum() == 0 || follows.compareTo(BigDecimal.ONE) > 0) {
            throw new IllegalArgumentException("Das Delta liegt zwischen 0 und 1.");
        }
        BigDecimal simple = underlying.multiply(ratio).divide(paper, Sums.EXACT);
        return new Leverage(simple, simple.multiply(follows));
    }

    /** Roughly what a move of the underlying does to the paper, in percent; it cannot lose more than everything. */
    public BigDecimal change(BigDecimal underlyingPercent) {
        return omega.multiply(underlyingPercent).max(Sums.HUNDRED.negate());
    }
}
