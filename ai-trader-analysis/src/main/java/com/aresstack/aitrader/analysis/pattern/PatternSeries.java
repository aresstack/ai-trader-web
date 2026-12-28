package com.aresstack.aitrader.analysis.pattern;

import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.util.List;

/**
 * The closed candles a detection runs on, as plain arrays. Candles after {@code closed} (the
 * running one of a live chart) are never read. A candle without all four prices, with a price
 * that is not positive or with a high below its low is marked invalid; no pattern uses it.
 */
public final class PatternSeries {
    private final double[] open;
    private final double[] high;
    private final double[] low;
    private final double[] close;
    private final boolean[] valid;
    private final int size;

    private PatternSeries(double[] open, double[] high, double[] low, double[] close, int size) {
        this.open = open;
        this.high = high;
        this.low = low;
        this.close = close;
        this.size = size;
        this.valid = new boolean[size];
        for (int i = 0; i < size; i++) {
            valid[i] = open[i] > 0 && high[i] > 0 && low[i] > 0 && close[i] > 0 && high[i] >= low[i]
                    && high[i] >= Math.max(open[i], close[i]) && low[i] <= Math.min(open[i], close[i]);
        }
    }

    /** All candles count as closed. */
    public static PatternSeries of(List<Candle> candles) {
        return of(candles, candles.size());
    }

    /** Only the first {@code closed} candles are used; the rest is still forming. */
    public static PatternSeries of(List<Candle> candles, int closed) {
        int size = Math.max(0, Math.min(closed, candles.size()));
        double[] open = new double[size];
        double[] high = new double[size];
        double[] low = new double[size];
        double[] close = new double[size];
        for (int i = 0; i < size; i++) {
            Candle candle = candles.get(i);
            open[i] = value(candle.open());
            high[i] = value(candle.high());
            low[i] = value(candle.low());
            close[i] = value(candle.close());
        }
        return new PatternSeries(open, high, low, close, size);
    }

    public static PatternSeries of(double[] open, double[] high, double[] low, double[] close) {
        int size = Math.min(Math.min(open.length, high.length), Math.min(low.length, close.length));
        return new PatternSeries(open.clone(), high.clone(), low.clone(), close.clone(), size);
    }

    /** The first {@code length} candles, as they were known at that time. */
    public PatternSeries prefix(int length) {
        return new PatternSeries(open, high, low, close, Math.max(0, Math.min(length, size)));
    }

    private static double value(BigDecimal price) {
        return price == null ? Double.NaN : price.doubleValue();
    }

    public int size() {
        return size;
    }

    public double open(int index) {
        return open[index];
    }

    public double high(int index) {
        return high[index];
    }

    public double low(int index) {
        return low[index];
    }

    public double close(int index) {
        return close[index];
    }

    public boolean valid(int index) {
        return index >= 0 && index < size && valid[index];
    }

    /** True when every candle from {@code from} to {@code to} (both included) is usable. */
    public boolean valid(int from, int to) {
        if (from < 0 || to >= size) return false;
        for (int i = from; i <= to; i++) {
            if (!valid[i]) return false;
        }
        return true;
    }

    public double range(int index) {
        return high[index] - low[index];
    }

    public double body(int index) {
        return Math.abs(close[index] - open[index]);
    }

    public double bodyHigh(int index) {
        return Math.max(open[index], close[index]);
    }

    public double bodyLow(int index) {
        return Math.min(open[index], close[index]);
    }

    public double upperShadow(int index) {
        return high[index] - bodyHigh(index);
    }

    public double lowerShadow(int index) {
        return bodyLow(index) - low[index];
    }

    public boolean white(int index) {
        return close[index] > open[index];
    }

    public boolean black(int index) {
        return close[index] < open[index];
    }

    /**
     * Mean high-low range of the {@code period} candles before {@code index} (the candle itself
     * excluded); NaN when fewer valid candles exist. Flat candles count with a range of zero.
     */
    public double averageRange(int index, int period) {
        if (index - period < 0) return Double.NaN;
        double sum = 0;
        for (int i = index - period; i < index; i++) {
            if (!valid[i]) return Double.NaN;
            sum += high[i] - low[i];
        }
        return sum / period;
    }

    /** Mean body of the {@code period} candles before {@code index}; NaN when fewer valid candles exist. */
    public double averageBody(int index, int period) {
        if (index - period < 0) return Double.NaN;
        double sum = 0;
        for (int i = index - period; i < index; i++) {
            if (!valid[i]) return Double.NaN;
            sum += Math.abs(close[i] - open[i]);
        }
        return sum / period;
    }
}
