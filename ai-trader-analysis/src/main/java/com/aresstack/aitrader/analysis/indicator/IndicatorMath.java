package com.aresstack.aitrader.analysis.indicator;

import java.util.Arrays;

/**
 * Plain-array calculations for the indicators Ta4j 0.18 either lacks (Momentum, historical
 * volatility, the A/D oscillator, the weighted close) or computes with a division by zero on
 * bars without range (Stochastik, Williams %R, the A/D line). Every result is aligned with the
 * input; {@code NaN} marks warm-up bars.
 */
final class IndicatorMath {
    private IndicatorMath() {
    }

    /**
     * Fast %K: position of the close within the high-low range of the last {@code period} bars,
     * 0 to 100. A window without range keeps the previous value (50 before the first one), so a
     * flat, illiquid stretch does not tear holes into the line.
     */
    static double[] stochasticK(double[] high, double[] low, double[] close, int period) {
        double[] result = nan(close.length);
        double previous = 50;
        for (int i = period - 1; i < close.length; i++) {
            double highest = Double.NEGATIVE_INFINITY;
            double lowest = Double.POSITIVE_INFINITY;
            for (int j = i - period + 1; j <= i; j++) {
                highest = Math.max(highest, high[j]);
                lowest = Math.min(lowest, low[j]);
            }
            if (highest > lowest) previous = 100 * (close[i] - lowest) / (highest - lowest);
            result[i] = previous;
        }
        return result;
    }

    /** Simple moving average over the defined values; the first result needs {@code period} of them in a row. */
    static double[] sma(double[] values, int period) {
        double[] result = nan(values.length);
        double sum = 0;
        int run = 0;
        for (int i = 0; i < values.length; i++) {
            if (Double.isNaN(values[i])) {
                sum = 0;
                run = 0;
                continue;
            }
            sum += values[i];
            run++;
            if (run > period) sum -= values[i - period];
            if (run >= period) result[i] = sum / period;
        }
        return result;
    }

    /** Close minus the close {@code period} bars earlier. */
    static double[] momentum(double[] close, int period) {
        double[] result = nan(close.length);
        for (int i = period; i < close.length; i++) result[i] = close[i] - close[i - period];
        return result;
    }

    /**
     * Sample standard deviation of the logarithmic returns within the last {@code period} closes,
     * in percent per bar. Windows with a non-positive price stay empty.
     */
    static double[] historicalVolatility(double[] close, int period) {
        double[] result = nan(close.length);
        int returns = period - 1;
        if (returns < 2) return result;
        for (int i = returns; i < close.length; i++) {
            double sum = 0;
            double[] logReturns = new double[returns];
            boolean valid = true;
            for (int j = 0; j < returns; j++) {
                double now = close[i - j];
                double before = close[i - j - 1];
                if (now <= 0 || before <= 0) {
                    valid = false;
                    break;
                }
                logReturns[j] = Math.log(now / before);
                sum += logReturns[j];
            }
            if (!valid) continue;
            double mean = sum / returns;
            double squares = 0;
            for (double value : logReturns) squares += (value - mean) * (value - mean);
            result[i] = 100 * Math.sqrt(squares / (returns - 1));
        }
        return result;
    }

    /** Accumulation/Distribution line: running sum of the close location value times the volume. */
    static double[] accumulationDistribution(double[] high, double[] low, double[] close, double[] volume) {
        double[] result = new double[close.length];
        double total = 0;
        for (int i = 0; i < close.length; i++) {
            double range = high[i] - low[i];
            if (range > 0) total += ((close[i] - low[i]) - (high[i] - close[i])) / range * volume[i];
            result[i] = total;
        }
        return result;
    }

    /**
     * Accumulation/Distribution oscillator as in the former ProTrader:
     * {@code ((high - open) + (close - low)) / (2 * (high - low))}, 0 to 1. Bars without range
     * repeat the previous value.
     */
    static double[] adOscillator(double[] open, double[] high, double[] low, double[] close) {
        double[] result = nan(close.length);
        double previous = Double.NaN;
        for (int i = 0; i < close.length; i++) {
            double range = high[i] - low[i];
            if (range > 0) previous = ((high[i] - open[i]) + (close[i] - low[i])) / (2 * range);
            result[i] = previous;
        }
        return result;
    }

    /** {@code (high + low + weight * close) / (2 + weight)}. */
    static double[] weightedClose(double[] high, double[] low, double[] close, double weight) {
        double[] result = new double[close.length];
        for (int i = 0; i < close.length; i++) result[i] = (high[i] + low[i] + weight * close[i]) / (2 + weight);
        return result;
    }

    static double[] nan(int length) {
        double[] values = new double[length];
        Arrays.fill(values, Double.NaN);
        return values;
    }
}
