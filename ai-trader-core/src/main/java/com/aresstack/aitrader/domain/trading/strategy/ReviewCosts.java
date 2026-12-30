package com.aresstack.aitrader.domain.trading.strategy;

/**
 * What a purchase and a sale are assumed to cost when strategies are checked against the past, in
 * percent of the amount traded: fees plus half the gap between the two sides of the price.
 *
 * @param assumed whether the fee is a plain assumption because no confirmed tariff answered
 * @param basis   where the figures come from, in one sentence for a tooltip
 */
public record ReviewCosts(double buyPercent, double sellPercent, boolean assumed, String basis) {
    public static final ReviewCosts NONE = new ReviewCosts(0, 0, false, "");

    public ReviewCosts {
        if (!(buyPercent >= 0) || !(sellPercent >= 0) || buyPercent >= 100 || sellPercent >= 100) {
            throw new IllegalArgumentException("Costs must be between 0 and 100 percent.");
        }
        basis = basis == null ? "" : basis;
    }

    /** What is left of a price move from {@code bought} to {@code sold}, in percent of the money put in. */
    public double result(double bought, double sold) {
        return (sold * (1 - sellPercent / 100) / (bought * (1 + buyPercent / 100)) - 1) * 100;
    }
}
