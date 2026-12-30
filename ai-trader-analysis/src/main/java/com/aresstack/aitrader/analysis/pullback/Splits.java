package com.aresstack.aitrader.analysis.pullback;

/**
 * Recognises a share split from the prices alone: overnight the price drops to about a half, a
 * third or a quarter, the day itself is quiet, and the volume grows about as much as there are
 * more shares. A company whose price really halves is traded many times as much on that day.
 */
final class Splits {
    private static final double[] RATIOS = {1.5, 2, 3, 4, 5, 6, 7, 8, 10, 12, 15, 20, 25, 30, 50};
    /** How far the opening may lie from the exact price after a split. */
    private static final double OPENING = 0.05;
    private static final double CLOSE = 0.09;
    /** Largest range of the day as a share of the price; a real crash moves far more. */
    private static final double QUIET = 0.1;
    /** Volume against the usual one, beyond the larger number of shares, that is still no rush. */
    private static final double RUSH = 2.5;
    private static final int USUAL_DAYS = 20;

    private Splits() {
    }

    /** New shares for one old one at this bar; below 1 when shares were put together, 1 without a split. */
    static double at(float[] open, float[] high, float[] low, float[] close, float[] volume, int index) {
        double before = close[index - 1];
        double gap = open[index] / before;
        if (gap > 0.7 && gap < 1.6) return 1;
        double range = (high[index] - low[index]) / (double) close[index];
        if (range > QUIET) return 1;
        for (double ratio : RATIOS) {
            // Three for two looks like an ordinary crash; it has to fit very closely.
            double tolerance = ratio < 2 ? OPENING / 2 : OPENING;
            if (fits(gap, 1 / ratio, tolerance) && fits(close[index] / before, 1 / ratio, CLOSE) && !rush(volume, index, ratio)) return ratio;
            if (ratio >= 2 && fits(gap, ratio, tolerance) && fits(close[index] / before, ratio, CLOSE)) return 1 / ratio;
        }
        return 1;
    }

    /** The same for the running day, whose volume tells nothing yet: the exchange states yesterday's close in today's shares. */
    static double stated(double stored, double previousClose) {
        if (stored <= 0 || previousClose <= 0) return 1;
        double gap = previousClose / stored;
        for (double ratio : RATIOS) {
            if (fits(gap, 1 / ratio, 0.01)) return ratio;
            if (ratio >= 2 && fits(gap, ratio, 0.01)) return 1 / ratio;
        }
        return 1;
    }

    private static boolean fits(double value, double wanted, double tolerance) {
        return Math.abs(value / wanted - 1) <= tolerance;
    }

    private static boolean rush(float[] volume, int index, double ratio) {
        double sum = 0;
        int count = 0;
        for (int i = Math.max(0, index - USUAL_DAYS); i < index; i++) {
            if (volume[i] <= 0) continue;
            sum += volume[i];
            count++;
        }
        // Without a volume nothing tells a halved price from two for one, except that this is rare.
        if (count < USUAL_DAYS / 2 || volume[index] <= 0) return ratio < 3;
        return volume[index] > sum / count * ratio * RUSH;
    }
}
