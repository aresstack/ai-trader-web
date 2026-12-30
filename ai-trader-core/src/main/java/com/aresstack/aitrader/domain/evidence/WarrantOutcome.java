package com.aresstack.aitrader.domain.evidence;

/**
 * What the same purchases had brought with a {@link TypicalWarrant} instead of the share. A warrant multiplies the move
 * of the share but loses a little of its value every day and costs more to buy and sell, so a signal that is right more
 * often than not may still lose money with it. All figures in percent, results of the amount paid.
 *
 * @param cases      the cases it could be calculated for; it takes some months of prices before the signal
 * @param mean       average result
 * @param gains      share of the cases that ended with a gain
 * @param usualMean  average result with comparable shares without the signal, bought on the same days
 * @param usualGains how many of those ended with a gain
 */
public record WarrantOutcome(int cases, double mean, double gains, double usualMean, double usualGains) {
    /** Average result beyond the usual one. */
    public double advantage() {
        return mean - usualMean;
    }
}
