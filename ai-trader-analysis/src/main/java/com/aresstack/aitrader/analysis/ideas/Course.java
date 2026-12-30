package com.aresstack.aitrader.analysis.ideas;

import com.aresstack.aitrader.application.ideas.IdeaStock;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;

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
    private final Map<Class<?>, Object> shared = new HashMap<>();
    private List<Candle> candles;

    private Course(List<DailyBar> bars) {
        this.bars = bars;
        int size = bars.size();
        open = new double[size];
        high = new double[size];
        low = new double[size];
        close = new double[size];
        volume = new double[size];
        for (int i = 0; i < size; i++) {
            DailyBar bar = bars.get(i);
            open[i] = bar.open().doubleValue();
            high[i] = bar.high().doubleValue();
            low[i] = bar.low().doubleValue();
            close[i] = bar.close().doubleValue();
            volume[i] = bar.volume() == null ? Double.NaN : bar.volume().doubleValue();
        }
        sma20 = average(close, 20);
        sma50 = average(close, 50);
        sma200 = average(close, LONG);
        atr = trueRange(high, low, close, 14);
        rsi = strength(close, 14);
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

    /** The same days as candles, for the parts of the program that work on those. */
    synchronized List<Candle> candles() {
        if (candles == null) {
            candles = bars.stream().map(bar -> new Candle(bar.session().atTime(12, 0).toInstant(ZoneOffset.UTC), bar.open(), bar.high(), bar.low(),
                    bar.close(), bar.volume() == null ? BigDecimal.ZERO : bar.volume())).toList();
        }
        return candles;
    }

    /** Something several rules need and that takes a while, such as the recognised patterns; computed once. */
    synchronized <T> T share(Class<T> type, Function<Course, T> compute) {
        Object known = shared.get(type);
        if (known == null) {
            known = compute.apply(this);
            shared.put(type, known);
        }
        return type.cast(known);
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
        double[] gain = new double[close.length], loss = new double[close.length];
        for (int i = 1; i < close.length; i++) {
            gain[i] = Math.max(0, close[i] - close[i - 1]);
            loss[i] = Math.max(0, close[i - 1] - close[i]);
        }
        double[] up = smoothed(gain, period), down = smoothed(loss, period);
        double[] result = unknown(close.length);
        for (int i = period - 1; i < close.length; i++) result[i] = down[i] == 0 ? (up[i] == 0 ? 50 : 100) : 100 - 100 / (1 + up[i] / down[i]);
        return result;
    }

    private static double[] smoothed(double[] values, int period) {
        double[] result = unknown(values.length);
        double current = 0;
        for (int i = 0; i < values.length; i++) {
            current = i == 0 ? values[0] : current + (values[i] - current) / period;
            if (i >= period - 1) result[i] = current;
        }
        return result;
    }

    private static double[] unknown(int length) {
        double[] values = new double[length];
        Arrays.fill(values, Double.NaN);
        return values;
    }
}
