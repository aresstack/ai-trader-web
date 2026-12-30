package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.domain.evidence.Situation;

/**
 * Where a price is heading, by the rule most investors know: above a rising 200-day average is an
 * uptrend, below a falling one a downtrend, anything else no clear trend. The same rule tells the
 * phase of the whole market from the average of its shares. Each day is judged by its own close and
 * the days before it only.
 */
final class TrendState {
    static final int AVERAGE = 200;
    /** The average counts as rising when it is higher than this many trading days ago. */
    static final int SLOPE = 20;

    private TrendState() {
    }

    /** Per day the ordinal of {@link Situation.Trend}; {@code ANY} (0) while the history is too short to tell. */
    static byte[] of(double[] close) {
        byte[] state = new byte[close.length];
        double[] average = average(close, AVERAGE);
        for (int i = AVERAGE - 1 + SLOPE; i < close.length; i++) {
            boolean rising = average[i] > average[i - SLOPE];
            Situation.Trend trend = close[i] > average[i] && rising ? Situation.Trend.UP
                    : close[i] < average[i] && !rising ? Situation.Trend.DOWN : Situation.Trend.SIDEWAYS;
            state[i] = (byte) trend.ordinal();
        }
        return state;
    }

    /** Simple average of the last {@code period} values, NaN before there are enough. */
    static double[] average(double[] values, int period) {
        double[] average = new double[values.length];
        double sum = 0;
        for (int i = 0; i < values.length; i++) {
            sum += values[i];
            if (i >= period) sum -= values[i - period];
            average[i] = i >= period - 1 ? sum / period : Double.NaN;
        }
        return average;
    }
}
