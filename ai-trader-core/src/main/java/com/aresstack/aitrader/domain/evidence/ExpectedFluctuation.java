package com.aresstack.aitrader.domain.evidence;

/**
 * How much a share was expected to fluctuate over the coming months, judged by its closing prices until then. The price of
 * a {@link TypicalWarrant} hangs on that: a crash makes warrants dear, and once the share has calmed down they are cheaper
 * again. Whoever buys one after a crash loses that, even if the price recovers.
 *
 * <p>The common model for it (GARCH) with common numbers: every day's move counts a little more than the ones before it,
 * and whatever is above or below the average of the last year has faded away by half after about seven weeks. A single
 * extreme day counts only up to a limit, because issuers do not take one crash for the beginning of many.
 */
public final class ExpectedFluctuation {
    /** Trading days with prices it takes before anything is said. */
    public static final int LEAST = 60;

    /** Trading days the usual fluctuation of the share is averaged over, and those of a year. */
    private static final int USUAL = 250, YEAR = 252;
    /** Trading days looked ahead, about as many as the warrants still run. */
    private static final int AHEAD = 62;
    /** How much the newest move counts, and how much stays from one day to the next of what was expected before it. */
    private static final double NEWEST = 0.06, KEPT = 0.92;
    /** The largest move that counts in full, as a multiple of the one that was to be expected. */
    private static final double LARGEST = 3;
    /** The part of what is unusual today that is left on average over the days ahead. */
    private static final double LASTING = (1 - Math.pow(NEWEST + KEPT, AHEAD)) / (AHEAD * (1 - NEWEST - KEPT));

    private ExpectedFluctuation() {
    }

    /** @return per day a year's worth as a fraction (0.3 means 30 %), NaN for the first {@value LEAST} days */
    public static float[] of(float[] close) {
        float[] expected = new float[close.length];
        double[] squares = new double[close.length];
        double sum = 0, next = 0;
        for (int i = 0; i < close.length; i++) {
            if (i > 0) {
                double move = Math.log(close[i] / (double) close[i - 1]);
                squares[i] = move * move;
                sum += squares[i];
            }
            if (i > USUAL) sum -= squares[i - USUAL];
            if (i < LEAST) {
                expected[i] = Float.NaN;
                continue;
            }
            double usual = Math.max(0, sum) / Math.min(i, USUAL);
            next = i == LEAST ? usual : (1 - NEWEST - KEPT) * usual + NEWEST * Math.min(squares[i], LARGEST * LARGEST * next) + KEPT * next;
            expected[i] = (float) Math.sqrt((usual + (next - usual) * LASTING) * YEAR);
        }
        return expected;
    }
}
