package com.aresstack.aitrader.analysis.ideas;

/**
 * What became of one rule's signals in one security. Kept for every security and rule, so it is packed tightly.
 *
 * @param days    day of each signal, counted from 1970, oldest first
 * @param results result of each case after costs, in percent
 * @param hits    how many reached the target
 * @param usual   what buying the same security on any day brought on average; NaN when that is unknown
 */
record Cases(int[] days, float[] results, int hits, double usual) {
    static final Cases NONE = new Cases(new int[0], new float[0], 0, Double.NaN);

    int count() {
        return days.length;
    }
}
