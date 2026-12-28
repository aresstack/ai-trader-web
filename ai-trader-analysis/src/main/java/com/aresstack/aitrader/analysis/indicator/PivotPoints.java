package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;

import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Classic daily pivot points: every candle of a day carries the levels computed from high, low
 * and close of the trading day before it. {@code P = (H + L + C) / 3}, {@code R1 = 2P - L},
 * {@code S1 = 2P - H}, {@code R2 = P + (H - L)}, {@code S2 = P - (H - L)}.
 *
 * <p>The days come from the daily candles where given, and from the chart's own candles for
 * every day those do not cover. A day never uses its own or a later day's prices, so the
 * running day cannot move its own levels. Candles without an earlier day stay {@code NaN}.
 */
final class PivotPoints {
    private PivotPoints() {
    }

    record Levels(double[] pivot, double[] resistance1, double[] support1, double[] resistance2, double[] support2) {
    }

    private record Day(double high, double low, double close) {
        Day extend(double nextHigh, double nextLow, double nextClose) {
            return new Day(Math.max(high, nextHigh), Math.min(low, nextLow), nextClose);
        }
    }

    static Levels of(List<Candle> candles, List<Candle> dailyCandles, ZoneId zone) {
        int count = candles.size();
        Levels levels = new Levels(nan(count), nan(count), nan(count), nan(count), nan(count));
        TreeMap<LocalDate, Day> days = new TreeMap<>();
        for (Candle candle : candles) {
            double high = candle.high().doubleValue();
            double low = candle.low().doubleValue();
            double close = candle.close().doubleValue();
            days.merge(candle.time().atZone(zone).toLocalDate(), new Day(high, low, close),
                    (known, next) -> known.extend(high, low, close));
        }
        // A whole day's candle is better than the part of the day the chart happens to show.
        for (Candle candle : dailyCandles) {
            days.put(candle.time().atZone(zone).toLocalDate(),
                    new Day(candle.high().doubleValue(), candle.low().doubleValue(), candle.close().doubleValue()));
        }
        for (int i = 0; i < count; i++) {
            Map.Entry<LocalDate, Day> before = days.lowerEntry(candles.get(i).time().atZone(zone).toLocalDate());
            if (before == null) continue;
            Day day = before.getValue();
            double pivot = (day.high() + day.low() + day.close()) / 3;
            double range = day.high() - day.low();
            levels.pivot()[i] = pivot;
            levels.resistance1()[i] = 2 * pivot - day.low();
            levels.support1()[i] = 2 * pivot - day.high();
            levels.resistance2()[i] = pivot + range;
            levels.support2()[i] = pivot - range;
        }
        return levels;
    }

    private static double[] nan(int length) {
        double[] values = new double[length];
        java.util.Arrays.fill(values, Double.NaN);
        return values;
    }
}
