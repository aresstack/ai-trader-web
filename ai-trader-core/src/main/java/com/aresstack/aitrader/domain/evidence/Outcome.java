package com.aresstack.aitrader.domain.evidence;

import java.util.Objects;
import java.util.Optional;

/**
 * How the price had moved a number of trading days after a signal, compared with what was usual
 * without it. All price moves and shares are in percent (1.1 means 1.1 %).
 *
 * <p>Bought at the first price of the day after the signal, because nobody can act earlier on a
 * closing price, and looked at again at the close of the given trading day.
 *
 * <p>"Usual" is what comparable shares did over the same days: shares of the same market in the same
 * trend, about as restless as the one with the signal, that gave no such signal. So neither a good
 * year nor a recovering market nor the kind of share it prefers is credited to the signal.
 *
 * @param days           trading days after the signal
 * @param cases          how often the signal was given and the days after it have passed
 * @param dates          on how many different days; many shares often show the same signal on the same day
 * @param mean           average price move
 * @param median         half of the cases did better, half did worse
 * @param higher         share of the cases in which the price stood higher; unchanged counts half
 * @param usualMean      average price move of the shares without the signal over the same days
 * @param usualHigher    how many of them stood higher
 * @param low            lower end of the range the difference to the usual move lies in with 95 % certainty
 * @param high           upper end of that range
 * @param anyDay         average price move after any day of the measured time in the same situation, signal or not
 * @param checkCases     cases of the later period, which was kept apart to check what the earlier one showed
 * @param checkAdvantage difference to the usual move in that later period
 * @param warrant        what a warrant on the share had brought instead; empty where that was not calculated
 */
public record Outcome(int days, int cases, int dates, double mean, double median, double higher, double usualMean,
                      double usualHigher, double low, double high, double anyDay, int checkCases, double checkAdvantage,
                      Verdict verdict, Optional<WarrantOutcome> warrant) {
    /** With fewer cases nothing is said about a signal, however clear they look. */
    public static final int FEWEST_CASES = 30;

    public Outcome {
        Objects.requireNonNull(verdict, "verdict");
        Objects.requireNonNull(warrant, "warrant");
    }

    /** About the share only. */
    public Outcome(int days, int cases, int dates, double mean, double median, double higher, double usualMean, double usualHigher,
                   double low, double high, double anyDay, int checkCases, double checkAdvantage, Verdict verdict) {
        this(days, cases, dates, mean, median, higher, usualMean, usualHigher, low, high, anyDay, checkCases, checkAdvantage, verdict, Optional.empty());
    }

    public Outcome with(WarrantOutcome warrant) {
        return new Outcome(days, cases, dates, mean, median, higher, usualMean, usualHigher, low, high, anyDay, checkCases, checkAdvantage, verdict,
                Optional.of(warrant));
    }

    /** Average price move beyond the usual one. */
    public double advantage() {
        return mean - usualMean;
    }

    /** True when there are enough cases for a statement, whatever it says. */
    public boolean enough() {
        return verdict != Verdict.TOO_FEW;
    }

    /** What a warrant had brought, where there are enough cases for a statement about it. */
    public Optional<WarrantOutcome> warrantIfEnough() {
        return enough() ? warrant.filter(one -> one.cases() >= FEWEST_CASES) : Optional.empty();
    }

    /** Share of the cases that went the expected way; for an open expectation the share that rose. */
    public double hits(Expectation expectation) {
        return expectation == Expectation.LOWER ? 100 - higher : higher;
    }

    /** The same share among the shares without the signal. */
    public double usualHits(Expectation expectation) {
        return expectation == Expectation.LOWER ? 100 - usualHigher : usualHigher;
    }
}
