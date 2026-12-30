package com.aresstack.aitrader.analysis.evidence;

import com.aresstack.aitrader.analysis.reference.TrendHorizon;
import com.aresstack.aitrader.domain.evidence.Situation;

/**
 * Where a price is heading, by the rule most investors know: above a rising 200-day average is an
 * uptrend, below a falling one a downtrend, anything else no clear trend. The same rule tells the
 * phase of the whole market from the average of its shares. Each day is judged by its own close and
 * the days before it only. It is the long-term trend the charts tell ({@link TrendHorizon}).
 */
final class TrendState {
    static final int AVERAGE = TrendHorizon.LONG.average();

    private TrendState() {
    }

    /** Per day the ordinal of {@link Situation.Trend}; {@code ANY} (0) while the history is too short to tell. */
    static byte[] of(double[] close) {
        return TrendHorizon.LONG.trends(close);
    }

    /** Simple average of the last {@code period} values, NaN before there are enough. */
    static double[] average(double[] values, int period) {
        return TrendHorizon.averages(values, period);
    }
}
