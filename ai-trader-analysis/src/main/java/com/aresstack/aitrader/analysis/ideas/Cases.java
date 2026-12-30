package com.aresstack.aitrader.analysis.ideas;

/**
 * What became of one rule's signals in one security. Kept for every security and rule, so it is packed tightly. All
 * results are in percent.
 *
 * @param days     day of each signal, counted from 1970, oldest first
 * @param results  result of each case after costs
 * @param warrants result of the same case with a warrant on the share; NaN while the prices before it were too few
 * @param hits     how many reached the target
 * @param usual    what buying the same security on any day brought
 */
record Cases(int[] days, float[] results, float[] warrants, int hits, Usual usual) {
    static final Cases NONE = new Cases(new int[0], new float[0], new float[0], 0, Usual.UNKNOWN);

    /**
     * The yardstick; NaN stands for unknown.
     *
     * @param mean    average result after costs
     * @param warrant the same with a warrant
     * @param gains   share of the warrants that ended with a gain
     */
    record Usual(double mean, double warrant, double gains) {
        static final Usual UNKNOWN = new Usual(Double.NaN, Double.NaN, Double.NaN);
    }

    int count() {
        return days.length;
    }
}
