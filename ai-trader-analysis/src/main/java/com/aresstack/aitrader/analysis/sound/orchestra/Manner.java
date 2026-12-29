package com.aresstack.aitrader.analysis.sound.orchestra;

/**
 * How the lead voice plays, from the groups of indicators that have no direction: narrow and dry while the
 * fluctuation is squeezed together, wide once the price breaks out of that squeeze.
 */
public enum Manner {
    USUAL, NARROW, WIDE;

    /**
     * Bollinger's width of 20 closes counts as squeezed when it is among the lowest fifth of the last hundred
     * and clearly below what is usual there; without the second condition a market that always fluctuates
     * the same would count as squeezed a fifth of the time.
     */
    static final int PERIOD = 20;
    static final int LOOK_BACK = 100;
    static final double LOWEST_SHARE = 0.2;
    static final double BELOW_USUAL = 0.75;
    /** A break-out counts for this many candles after a squeeze, and is heard for this many. */
    static final int AFTER_SQUEEZE = 10;
    static final int HEARD = 3;

    /** @param closes the closes of closed candles, oldest first */
    public static Manner of(double[] closes) {
        int n = closes.length;
        if (n < PERIOD + 30) return USUAL;
        int from = Math.max(PERIOD - 1, n - LOOK_BACK);
        double[] width = new double[n];
        boolean[] outside = new boolean[n];
        for (int i = from; i < n; i++) {
            double mean = 0, squares = 0;
            for (int j = i - PERIOD + 1; j <= i; j++) mean += closes[j] / PERIOD;
            for (int j = i - PERIOD + 1; j <= i; j++) squares += (closes[j] - mean) * (closes[j] - mean) / PERIOD;
            double scatter = Math.sqrt(squares);
            width[i] = 4 * scatter / mean;
            outside[i] = Math.abs(closes[i] - mean) > 2 * scatter && scatter > 0;
        }
        boolean[] squeezed = new boolean[n];
        for (int i = from + 30; i < n; i++) {
            int lower = 0, count = 0;
            for (int j = from; j <= i; j++) {
                count++;
                if (width[j] < width[i]) lower++;
            }
            double[] sorted = java.util.Arrays.copyOfRange(width, from, i + 1);
            java.util.Arrays.sort(sorted);
            squeezed[i] = lower <= LOWEST_SHARE * count && width[i] < BELOW_USUAL * sorted[sorted.length / 2];
        }
        for (int i = n - 1; i >= Math.max(from + 30, n - HEARD); i--) {
            if (!outside[i]) continue;
            for (int j = i - 1; j >= Math.max(from + 30, i - AFTER_SQUEEZE); j--) if (squeezed[j]) return WIDE;
        }
        return squeezed[n - 1] ? NARROW : USUAL;
    }
}
