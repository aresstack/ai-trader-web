package com.aresstack.aitrader.analysis.sound;

import com.aresstack.aitrader.domain.Candle;

import java.util.List;

/**
 * How much the market is fluctuating, as the background of the market music lets it be heard: the scatter of
 * the last candles' returns, measured against the price itself and not against what was usual a moment ago,
 * so that a market which has been restless for an hour still sounds restless. No volume is needed.
 *
 * <p>This is the measure of the listening samples: the standard deviation of the returns of the last fifteen
 * candles, brought to one minute; {@value #FULL} (0.12 % a minute) and more counts as fully restless, below
 * {@value #STILL} of that the market counts as still and the background is silent.
 */
public final class MarketUnrest {
    /** Scatter of the returns per minute from which the market counts as fully restless. */
    static final double FULL = 0.0012;
    /** Share of {@link #FULL} below which the market counts as still. */
    static final double STILL = 0.15;
    private static final double SPAN = 0.45;
    private static final int CANDLES = 15;

    private MarketUnrest() {
    }

    /**
     * @param candles       the candles in order of time
     * @param closed        how many of them are closed
     * @param periodSeconds the length of one candle
     * @param price         the running price, counted as the close of the running candle; 0 or less to leave it out
     * @return 0 (still) to 1 (fully restless)
     */
    public static double of(List<Candle> candles, int closed, long periodSeconds, double price) {
        int end = Math.min(closed, candles.size());
        double[] closes = new double[CANDLES + 2];
        int count = 0;
        for (int i = Math.max(0, end - CANDLES - 1); i < end; i++) {
            Candle candle = candles.get(i);
            if (candle.close() == null || candle.close().doubleValue() <= 0) continue;
            closes[count++] = candle.close().doubleValue();
        }
        if (price > 0 && count > 0) closes[count++] = price;
        int returns = count - 1;
        if (returns < 2) return 0;
        double sum = 0;
        double[] change = new double[returns];
        for (int i = 0; i < returns; i++) {
            change[i] = closes[i + 1] / closes[i] - 1;
            sum += change[i];
        }
        double mean = sum / returns;
        double squares = 0;
        for (double each : change) squares += (each - mean) * (each - mean);
        double perMinute = Math.sqrt(squares / returns) / Math.sqrt(Math.max(1, periodSeconds) / 60.0);
        return activity(Math.min(1, perMinute / FULL));
    }

    /** Fine steps at the quiet end, so that a slightly restless market already differs from a still one. */
    static double activity(double share) {
        double x = Math.max(0, Math.min(1, (share - STILL) / SPAN));
        return Math.pow(x, 0.7);
    }
}
