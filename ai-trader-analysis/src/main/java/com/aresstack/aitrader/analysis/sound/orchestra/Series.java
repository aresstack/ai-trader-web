package com.aresstack.aitrader.analysis.sound.orchestra;

import com.aresstack.aitrader.domain.Candle;

import java.util.List;

/** Small figures on closing prices that several parts of the music read; no part sees a candle that is not closed. */
final class Series {
    private Series() {
    }

    /** The closes of the first {@code closed} candles that have a positive one, at most the newest {@code most}. */
    static double[] closes(List<Candle> candles, int closed, int most) {
        int size = candles == null ? 0 : Math.max(0, Math.min(closed, candles.size()));
        double[] all = new double[size];
        int count = 0;
        for (int i = 0; i < size; i++) {
            Candle candle = candles.get(i);
            if (candle == null || candle.close() == null || candle.close().signum() <= 0) continue;
            all[count++] = candle.close().doubleValue();
        }
        int from = Math.max(0, count - most);
        double[] result = new double[count - from];
        System.arraycopy(all, from, result, 0, result.length);
        return result;
    }

    /** Every {@code every}-th value, ending with the last: daily closes as weekly or monthly ones. */
    static double[] thinned(double[] values, int every) {
        if (every <= 1) return values;
        int count = (values.length + every - 1) / every;
        double[] result = new double[count];
        for (int i = 0; i < count; i++) result[count - 1 - i] = values[values.length - 1 - i * every];
        return result;
    }

    /** The exponential average of the values at their end. */
    static double ema(double[] values, int period) {
        double weight = 2.0 / (period + 1), average = values[0];
        for (int i = 1; i < values.length; i++) average += (values[i] - average) * weight;
        return average;
    }

    /** Wilder's RSI for every value; NaN before it is known. */
    static double[] rsi(double[] values, int period) {
        double[] result = new double[values.length];
        java.util.Arrays.fill(result, Double.NaN);
        if (values.length <= period) return result;
        double gain = 0, loss = 0;
        for (int i = 1; i <= period; i++) {
            double change = values[i] - values[i - 1];
            if (change > 0) gain += change;
            else loss -= change;
        }
        gain /= period;
        loss /= period;
        result[period] = loss == 0 ? (gain == 0 ? 50 : 100) : 100 - 100 / (1 + gain / loss);
        for (int i = period + 1; i < values.length; i++) {
            double change = values[i] - values[i - 1];
            gain = (gain * (period - 1) + Math.max(0, change)) / period;
            loss = (loss * (period - 1) + Math.max(0, -change)) / period;
            result[i] = loss == 0 ? (gain == 0 ? 50 : 100) : 100 - 100 / (1 + gain / loss);
        }
        return result;
    }

    /**
     * The trend group in one figure: the fast average against the slow one (12 against 26), as the MACD line
     * reads it. Nothing while they lie closer together than a quarter of a usual move.
     */
    static Direction trend(double[] closes) {
        if (closes.length < 35) return Direction.NONE;
        double usual = 0;
        for (int i = closes.length - 14; i < closes.length; i++) usual += Math.abs(closes[i] - closes[i - 1]) / 14;
        return Direction.of(ema(closes, 12) - ema(closes, 26), usual * 0.25);
    }

    /** The momentum group in one figure: the RSI of 14, above 55 up, below 45 down. */
    static Direction momentum(double[] closes) {
        if (closes.length < 20) return Direction.NONE;
        double value = rsi(closes, 14)[closes.length - 1];
        return Double.isNaN(value) ? Direction.NONE : Direction.of(value - 50, 5);
    }
}
