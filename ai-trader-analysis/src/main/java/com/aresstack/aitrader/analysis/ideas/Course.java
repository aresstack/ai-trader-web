package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.evidence.ExpectedFluctuation;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;

/**
 * The finished trading days of one security as plain arrays, with the lines several rules need. Every value at an
 * index is known at the close of that day. The lines are computed the way the chart computes them, so a figure in
 * a reason is the one the user sees there.
 */
final class Course {
    /** The 200-day line and what is needed to see where it is heading. */
    static final int LONG = 200;
    static final int TREND = 21;

    private final List<DailyBar> bars;
    final double[] open;
    final double[] high;
    final double[] low;
    final double[] close;
    /** Traded units per day; NaN where the source names none. */
    final double[] volume;
    final double[] sma20;
    final double[] sma50;
    final double[] sma200;
    final double[] atr;
    final double[] rsi;
    /** How much the security was expected to fluctuate, which is what a warrant is priced by; NaN for the first days. */
    final float[] expected;

    private Course(List<DailyBar> bars) {
        this.bars = bars;
        int size = bars.size();
        open = new double[size];
        high = new double[size];
        low = new double[size];
        close = new double[size];
        volume = new double[size];
        float[] closes = new float[size];
        for (int i = 0; i < size; i++) {
            DailyBar bar = bars.get(i);
            open[i] = bar.open().doubleValue();
            high[i] = bar.high().doubleValue();
            low[i] = bar.low().doubleValue();
            close[i] = bar.close().doubleValue();
            closes[i] = (float) close[i];
            volume[i] = bar.volume() == null ? Double.NaN : bar.volume().doubleValue();
        }
        sma20 = average(close, 20);
        sma50 = average(close, 50);
        sma200 = average(close, LONG);
        atr = trueRange(high, low, close, 14);
        rsi = strength(close, 14);
        expected = ExpectedFluctuation.of(closes);
    }

    /** The course of a security, computed once per run however many rules look at it. */
    static Course of(IdeaStock stock) {
        return stock.derive(Course.class, known -> new Course(known.bars()));
    }

    static Course of(List<DailyBar> bars) {
        return new Course(List.copyOf(bars));
    }

    List<DailyBar> bars() {
        return bars;
    }

    int size() {
        return bars.size();
    }

    int last() {
        return bars.size() - 1;
    }

    LocalDate day(int index) {
        return bars.get(index).session();
    }

    /** Index of the highest high from one day to another, both included; the later one of equals. */
    int highest(int from, int to) {
        int best = Math.max(0, from);
        for (int i = best + 1; i <= to; i++) if (high[i] >= high[best]) best = i;
        return best;
    }

    /** Index of the lowest low from one day to another, both included; the later one of equals. */
    int lowest(int from, int to) {
        int best = Math.max(0, from);
        for (int i = best + 1; i <= to; i++) if (low[i] <= low[best]) best = i;
        return best;
    }

    /** Change of the close over so many days, in percent; NaN when the history is shorter. */
    double change(int index, int days) {
        return index < days ? Double.NaN : (close[index] / close[index - days] - 1) * 100;
    }

    /** Whether the price stands above a rising 200-day line. */
    boolean uptrend(int index) {
        return index >= LONG + TREND - 1 && close[index] > sma200[index] && sma200[index] > sma200[index - TREND];
    }

    /** Whether the price stands below a falling 200-day line. */
    boolean downtrend(int index) {
        return index >= LONG + TREND - 1 && close[index] < sma200[index] && sma200[index] < sma200[index - TREND];
    }

    /** The average true range as a share of the price, in percent. */
    double atrPercent(int index) {
        return atr[index] / close[index] * 100;
    }

    /** The day's volume as a multiple of the average of the 50 days before; NaN when unknown. */
    double relativeVolume(int index) {
        double sum = 0;
        int days = 0;
        for (int i = Math.max(0, index - 50); i < index; i++) {
            if (Double.isNaN(volume[i])) continue;
            sum += volume[i];
            days++;
        }
        return days < 20 || sum == 0 || Double.isNaN(volume[index]) ? Double.NaN : volume[index] / (sum / days);
    }

    // ---- lines

    static double[] average(double[] values, int period) {
        double[] result = unknown(values.length);
        double sum = 0;
        for (int i = 0; i < values.length; i++) {
            sum += values[i];
            if (i >= period) sum -= values[i - period];
            if (i >= period - 1) result[i] = sum / period;
        }
        return result;
    }

    /** Wilder's average true range. */
    static double[] trueRange(double[] high, double[] low, double[] close, int period) {
        double[] range = new double[close.length];
        for (int i = 0; i < close.length; i++) {
            double before = i == 0 ? close[0] : close[i - 1];
            range[i] = i == 0 ? high[0] - low[0] : Math.max(high[i] - low[i], Math.max(Math.abs(high[i] - before), Math.abs(low[i] - before)));
        }
        return smoothed(range, period);
    }

    /** Wilder's relative strength index, 0 to 100. */
    static double[] strength(double[] close, int period) {
        double[] gain = new double[Math.max(0, close.length - 1)], loss = new double[gain.length];
        for (int i = 0; i < gain.length; i++) {
            gain[i] = Math.max(0, close[i + 1] - close[i]);
            loss[i] = Math.max(0, close[i] - close[i + 1]);
        }
        double[] up = smoothed(gain, period), down = smoothed(loss, period);
        double[] result = unknown(close.length);
        for (int i = period; i < close.length; i++) {
            double risen = up[i - 1], fallen = down[i - 1];
            result[i] = fallen == 0 ? (risen == 0 ? 50 : 100) : 100 - 100 / (1 + risen / fallen);
        }
        return result;
    }

    /** Wilder's average: the plain one of the first values, from then on each new value counts one part in {@code period}. */
    private static double[] smoothed(double[] values, int period) {
        double[] result = unknown(values.length);
        double sum = 0;
        for (int i = 0; i < values.length; i++) {
            if (i < period) sum += values[i];
            if (i >= period - 1) result[i] = i == period - 1 ? sum / period : result[i - 1] + (values[i] - result[i - 1]) / period;
        }
        return result;
    }

    private static double[] unknown(int length) {
        double[] values = new double[length];
        Arrays.fill(values, Double.NaN);
        return values;
    }
}
