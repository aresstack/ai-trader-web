package com.aresstack.aitrader.analysis.drawing;

import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

/** Synthetic 5-minute sessions with a night gap and projections over them. */
final class DrawingFixtures {
    static final Instant DAY_ONE = Instant.parse("2026-03-02T08:00:00Z");
    static final Instant DAY_TWO = Instant.parse("2026-03-03T08:00:00Z");

    private DrawingFixtures() {
    }

    /** Two sessions of 12 five-minute candles: 08:00–08:55 on two days. */
    static List<Candle> fiveMinuteSessions() {
        List<Candle> candles = new ArrayList<>();
        for (Instant day : List.of(DAY_ONE, DAY_TWO)) {
            for (int i = 0; i < 12; i++) candles.add(candle(day.plusSeconds(300L * i), 100 + candles.size()));
        }
        return candles;
    }

    /** The same two days as daily candles. */
    static List<Candle> dailyCandles() {
        return List.of(candle(Instant.parse("2026-03-02T00:00:00Z"), 100), candle(Instant.parse("2026-03-03T00:00:00Z"), 110));
    }

    static Candle candle(Instant time, double close) {
        BigDecimal value = BigDecimal.valueOf(close);
        return new Candle(time, value, value.add(BigDecimal.ONE), value.subtract(BigDecimal.ONE), value, 1000);
    }

    /** 800×400 plot showing all candles, prices 90 to 130. */
    static LinearChartProjection projection(List<Candle> candles, AggregationPeriod period) {
        return projection(candles, period, 0, 800.0 / candles.size(), 90, 130);
    }

    static LinearChartProjection projection(List<Candle> candles, AggregationPeriod period, int first, double step,
                                            double minimum, double maximum) {
        return new LinearChartProjection(TradingTimeAxis.of(candles, period), candles, 0, 800, 0, 400, first, step,
                minimum, maximum, null);
    }
}
