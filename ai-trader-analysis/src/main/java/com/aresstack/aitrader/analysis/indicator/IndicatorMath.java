package com.aresstack.aitrader.analysis.indicator;

import java.util.Arrays;

/**
 * Plain-array calculations for the indicators Ta4j 0.18 either lacks (Momentum, historical
 * volatility, the A/D oscillator, the weighted close), computes with a division by zero on
 * bars without range (Stochastik, Williams %R, the A/D line), takes far too long for on many
 * bars (Parabolic SAR) or starts differently from their inventor (everything with an average
 * after Wilder: RSI, ATR, ADX, Supertrend). Every result is aligned with the input; {@code NaN}
 * marks warm-up bars.
 */
final class IndicatorMath {
    private IndicatorMath() {
    }

    /**
     * Parabolic SAR: the stop that follows the price bar by bar. It speeds up with every new extreme and
     * changes sides when it is touched. The values are those of Ta4j, which needs a third of a second for
     * ten years of daily bars.
     */
    static double[] parabolicSar(double[] high, double[] low, double[] close, double step, double maximum) {
        double[] sar = nan(close.length);
        if (sar.length < 2) return sar;
        boolean rising = close[0] < close[1];
        double speed = step;
        double extreme = rising ? high[0] : low[0];
        sar[1] = rising ? low[0] : high[0];
        for (int i = 2; i < sar.length; i++) {
            double next = sar[i - 1] + speed * (extreme - sar[i - 1]);
            if (rising ? low[i] < next : high[i] >= next) {
                next = extreme;
                extreme = rising ? low[i] : high[i];
                speed = step;
                rising = !rising;
            } else if (rising ? high[i] > extreme : low[i] < extreme) {
                extreme = rising ? high[i] : low[i];
                speed = Math.min(speed + step, maximum);
            }
            // The stop never lies inside the two bars before.
            sar[i] = rising ? Math.min(next, Math.min(low[i - 1], low[i - 2])) : Math.max(next, Math.max(high[i - 1], high[i - 2]));
        }
        return sar;
    }

    /**
     * Wilder's average: the plain average of the first {@code period} values, from then on every new value
     * counts one part in {@code period}. Ta4j starts with the first value alone, which still counts a third
     * after 14 bars; a share with a short history, or a chart of months, never gets rid of that.
     */
    static double[] wilder(double[] values, int period) {
        double[] result = nan(values.length);
        double sum = 0;
        int known = 0;
        for (int i = 0; i < values.length; i++) {
            if (Double.isNaN(values[i])) {
                sum = 0;
                known = 0;
                continue;
            }
            known++;
            if (known <= period) {
                sum += values[i];
                if (known == period) result[i] = sum / period;
            } else {
                result[i] = (result[i - 1] * (period - 1) + values[i]) / period;
            }
        }
        return result;
    }

    /** Relative strength index after Wilder, 0 to 100: the share of the gains in all moves. 50 while the price has not moved. */
    static double[] rsi(double[] close, int period) {
        double[] gains = nan(close.length);
        double[] losses = nan(close.length);
        for (int i = 1; i < close.length; i++) {
            gains[i] = Math.max(0, close[i] - close[i - 1]);
            losses[i] = Math.max(0, close[i - 1] - close[i]);
        }
        double[] up = wilder(gains, period);
        double[] down = wilder(losses, period);
        double[] result = nan(close.length);
        for (int i = period; i < close.length; i++) result[i] = up[i] + down[i] > 0 ? 100 * up[i] / (up[i] + down[i]) : 50;
        return result;
    }

    /** What the price covered with each bar, a jump since the last close included. */
    static double[] trueRange(double[] high, double[] low, double[] close) {
        double[] result = new double[close.length];
        for (int i = 0; i < close.length; i++) {
            result[i] = i == 0 ? high[i] - low[i] : Math.max(high[i], close[i - 1]) - Math.min(low[i], close[i - 1]);
        }
        return result;
    }

    /** Average true range after Wilder. */
    static double[] averageTrueRange(double[] high, double[] low, double[] close, int period) {
        return wilder(trueRange(high, low, close), period);
    }

    /**
     * Directional movement after Wilder: how much of the range led to higher highs (+DI) and how much to lower
     * lows (-DI), in percent; how far the two lie apart (DX) and the average of that (ADX). Zero without any move.
     *
     * @return +DI, -DI, DX and ADX, each aligned with the bars
     */
    static double[][] directional(double[] high, double[] low, double[] close, int period) {
        int count = close.length;
        double[] range = trueRange(high, low, close);
        double[] rise = nan(count);
        double[] fall = nan(count);
        // The first bar has none before it to be compared with.
        if (count > 0) range[0] = Double.NaN;
        for (int i = 1; i < count; i++) {
            double up = high[i] - high[i - 1];
            double down = low[i - 1] - low[i];
            rise[i] = up > down && up > 0 ? up : 0;
            fall[i] = down > up && down > 0 ? down : 0;
        }
        double[] whole = wilder(range, period);
        double[] plus = wilder(rise, period);
        double[] minus = wilder(fall, period);
        double[] apart = nan(count);
        for (int i = period; i < count; i++) {
            plus[i] = whole[i] > 0 ? 100 * plus[i] / whole[i] : 0;
            minus[i] = whole[i] > 0 ? 100 * minus[i] / whole[i] : 0;
            double both = plus[i] + minus[i];
            apart[i] = both > 0 ? 100 * Math.abs(plus[i] - minus[i]) / both : 0;
        }
        return new double[][] {plus, minus, apart, wilder(apart, period)};
    }

    /**
     * Supertrend: a line so many average true ranges away from the middle of the bars, below a rising price and
     * above a falling one. It only ever moves towards the price and changes sides when the price closes beyond it.
     * It begins on the side the first {@code period} bars point to.
     */
    static double[] supertrend(double[] high, double[] low, double[] close, int period, double multiplier) {
        double[] result = nan(close.length);
        double[] average = averageTrueRange(high, low, close, period);
        int first = period - 1;
        if (first >= close.length) return result;
        boolean rising = close[first] >= close[0];
        double above = Double.NaN;
        double below = Double.NaN;
        for (int i = first; i < close.length; i++) {
            double middle = (high[i] + low[i]) / 2;
            double reach = multiplier * average[i];
            above = i == first || close[i - 1] > above ? middle + reach : Math.min(above, middle + reach);
            below = i == first || close[i - 1] < below ? middle - reach : Math.max(below, middle - reach);
            rising = rising ? close[i] >= below : close[i] > above;
            result[i] = rising ? below : above;
        }
        return result;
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

    /** Population standard deviation over the last {@code period} defined values in a row. */
    static double[] deviation(double[] values, int period) {
        double[] result = nan(values.length);
        int run = 0;
        for (int i = 0; i < values.length; i++) {
            run = Double.isNaN(values[i]) ? 0 : run + 1;
            if (run < period) continue;
            double mean = 0;
            for (int j = i - period + 1; j <= i; j++) mean += values[j];
            mean /= period;
            double squares = 0;
            for (int j = i - period + 1; j <= i; j++) squares += (values[j] - mean) * (values[j] - mean);
            result[i] = Math.sqrt(squares / period);
        }
        return result;
    }

    /**
     * Trend Detection Index after M. H. Pee. With the momentum {@code close - close[period]}:
     * TD is its sum over {@code period} bars, TDI is {@code |TD|} minus the absolute momentum of
     * the {@code period} bars before those. TDI above zero means a trend, the sign of TD its
     * direction. The third series is the marker: the highest value while the last trend points
     * up, the lowest while it points down, zero before the first trend.
     *
     * @return TDI, TD and the marker, each aligned with the closes
     */
    static double[][] trendDetection(double[] close, int period) {
        int count = close.length;
        double[] tdi = nan(count);
        double[] td = nan(count);
        double[] flag = nan(count);
        double[] momentum = momentum(close, period);
        double highest = Double.NEGATIVE_INFINITY;
        double lowest = Double.POSITIVE_INFINITY;
        for (int i = 3 * period - 1; i < count; i++) {
            double sum = 0;
            double earlier = 0;
            for (int j = i - period + 1; j <= i; j++) sum += momentum[j];
            for (int j = i - 2 * period + 1; j <= i - period; j++) earlier += Math.abs(momentum[j]);
            td[i] = sum;
            // Absolute momentum over 2n bars minus that over the last n bars: what the earlier half moved.
            tdi[i] = Math.abs(sum) - earlier;
            highest = Math.max(highest, Math.max(tdi[i], td[i]));
            lowest = Math.min(lowest, Math.min(tdi[i], td[i]));
        }
        double top = highest + Math.abs(highest) * 0.1;
        double bottom = lowest - Math.abs(lowest) * 0.1;
        double last = 0;
        for (int i = 3 * period - 1; i < count; i++) {
            if (tdi[i] > 0 && td[i] != 0) last = td[i] > 0 ? top : bottom;
            flag[i] = last;
        }
        return new double[][] {tdi, td, flag};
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
