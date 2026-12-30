package com.aresstack.aitrader.domain.evidence;

import java.util.Objects;

/**
 * How the price had moved a number of trading days after a signal, compared with what was usual on
 * the days without it. All price moves and shares are in percent (1.1 means 1.1 %).
 *
 * <p>Bought at the first price of the day after the signal, because nobody can act earlier on a
 * closing price, and looked at again at the close of the given trading day.
 *
 * @param days          trading days after the signal
 * @param cases         how often the signal was given and the days after it have passed
 * @param dates         on how many different days; many shares often show the same signal on the same day
 * @param mean          average price move
 * @param median        half of the cases did better, half did worse
 * @param higher        share of the cases in which the price stood higher; unchanged counts half
 * @param usualMean     average price move on the days without the signal in the same situation
 * @param usualHigher   share of the days without the signal after which the price stood higher
 * @param low           lower end of the range the difference to the usual move lies in with 95 % certainty
 * @param high          upper end of that range
 * @param againstMarket average difference to the average share of the same market over the same days
 * @param checkCases    cases of the later period, which was kept apart to check what the earlier one showed
 * @param checkAdvantage difference to the usual move in that later period
 */
public record Outcome(int days, int cases, int dates, double mean, double median, double higher, double usualMean,
                      double usualHigher, double low, double high, double againstMarket, int checkCases,
                      double checkAdvantage, Verdict verdict) {
    public Outcome {
        Objects.requireNonNull(verdict, "verdict");
    }

    /** Average price move beyond the usual one. */
    public double advantage() {
        return mean - usualMean;
    }

    /** True when there are enough cases for a statement, whatever it says. */
    public boolean enough() {
        return verdict != Verdict.TOO_FEW;
    }

    /** Share of the cases that went the expected way; for an open expectation the share that rose. */
    public double hits(Expectation expectation) {
        return expectation == Expectation.LOWER ? 100 - higher : higher;
    }

    /** The same share on the days without the signal. */
    public double usualHits(Expectation expectation) {
        return expectation == Expectation.LOWER ? 100 - usualHigher : usualHigher;
    }
}
