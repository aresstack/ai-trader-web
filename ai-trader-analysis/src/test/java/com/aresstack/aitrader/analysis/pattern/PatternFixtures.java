package com.aresstack.aitrader.analysis.pattern;

import java.util.ArrayList;
import java.util.List;

/** Synthetic candles for the pattern tests. */
final class PatternFixtures {
    enum Trend { DOWN, UP, FLAT }

    private PatternFixtures() {
    }

    /**
     * Twelve ordinary candles (body 1, range 1.4) that end with a close of 100, followed by the
     * given candles as {open, high, low, close}. DOWN falls one point per candle, UP rises, FLAT
     * alternates between 100 and 101.
     */
    static PatternSeries after(Trend trend, double[]... candles) {
        List<double[]> all = new ArrayList<>();
        for (int k = 0; k < 12; k++) {
            double open = switch (trend) {
                case DOWN -> 112 - k;
                case UP -> 88 + k;
                case FLAT -> k % 2 == 0 ? 100 : 101;
            };
            double close = switch (trend) {
                case DOWN -> open - 1;
                case UP -> open + 1;
                case FLAT -> k % 2 == 0 ? 101 : 100;
            };
            all.add(new double[] {open, Math.max(open, close) + 0.2, Math.min(open, close) - 0.2, close});
        }
        all.addAll(List.of(candles));
        return series(all);
    }

    static PatternSeries series(List<double[]> candles) {
        int n = candles.size();
        double[] open = new double[n], high = new double[n], low = new double[n], close = new double[n];
        for (int i = 0; i < n; i++) {
            open[i] = candles.get(i)[0];
            high[i] = candles.get(i)[1];
            low[i] = candles.get(i)[2];
            close[i] = candles.get(i)[3];
        }
        return PatternSeries.of(open, high, low, close);
    }

    /**
     * A price path: starts at {@code start} and then runs in straight legs, each given as
     * (candles, target price). Every candle opens at the previous close, closes on the path and
     * has shadows of 0.1.
     */
    static PatternSeries path(double start, double... legs) {
        List<double[]> candles = new ArrayList<>();
        double price = start;
        for (int k = 0; k + 1 < legs.length; k += 2) {
            int bars = (int) legs[k];
            double target = legs[k + 1];
            double from = price;
            for (int b = 1; b <= bars; b++) {
                double close = from + (target - from) * b / bars;
                candles.add(new double[] {price, Math.max(price, close) + 0.1, Math.min(price, close) - 0.1, close});
                price = close;
            }
        }
        return series(candles);
    }
}
