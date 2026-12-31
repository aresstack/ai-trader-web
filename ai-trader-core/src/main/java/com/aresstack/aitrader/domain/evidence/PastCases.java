package com.aresstack.aitrader.domain.evidence;

import java.util.List;

/**
 * What became of a signal case by case.
 *
 * @param days        trading days a share would have been held
 * @param finished    how many cases have lasted that long; {@link #newest} may hold fewer of them
 * @param higher      how many of these ended above the price they were bought at
 * @param lower       how many ended below it
 * @param usualHigher on how many percent of all its days, in the same situation, the share stood higher after as many days;
 *                    NaN where that is not reckoned, as for all shares together
 * @param usualLower  the same for lower
 * @param newest      the cases, newest first
 */
public record PastCases(int days, int finished, int higher, int lower, double usualHigher, double usualLower, List<PastCase> newest) {
    public PastCases {
        if (days < 1) throw new IllegalArgumentException("A share is held for a day at least.");
        newest = List.copyOf(newest);
    }

    /** Nothing is known. */
    public static PastCases none(int days) {
        return new PastCases(days, 0, 0, 0, Double.NaN, Double.NaN, List.of());
    }

    /** Finished cases that went the way the signal is read: lower after one for falling prices, else higher. */
    public int hits(Expectation expectation) {
        return expectation == Expectation.LOWER ? lower : higher;
    }

    /** How many of as many purchases on any days would have gone that way; NaN where that is not reckoned. */
    public double usualHits(Expectation expectation) {
        return finished * (expectation == Expectation.LOWER ? usualLower : usualHigher) / 100;
    }

    /** Whether a case has not lasted as long as the share would be held. */
    public boolean running(PastCase one) {
        return one.passed() < days;
    }
}
