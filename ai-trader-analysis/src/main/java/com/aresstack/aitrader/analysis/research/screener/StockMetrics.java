package com.aresstack.aitrader.analysis.research.screener;

import com.aresstack.aitrader.analysis.indicator.IndicatorEngine;
import com.aresstack.aitrader.analysis.indicator.IndicatorSpec;
import com.aresstack.aitrader.analysis.indicator.IndicatorType;
import com.aresstack.aitrader.application.research.history.DailyBar;
import com.aresstack.aitrader.application.research.history.DailySeries;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;

/**
 * What a screener looks at, computed from the daily bars of one security. A figure the bars do
 * not carry is {@code NaN}: too short a history for an average, or a venue without volume.
 *
 * @param session         day of the newest bar; every figure is as of its close
 * @param change          newest close against the close before, in percent
 * @param sma200Trend     the 200-day average against its value 21 sessions earlier, in percent
 * @param averageVolume   mean daily volume of the last 63 sessions (three months)
 * @param relativeVolume  newest volume divided by the average volume
 * @param lossInAtr       the day's loss in multiples of the 14-day average true range of the day
 *                        before; negative on a day with a gain
 * @param homeVolume      true when the volume is the home market's
 */
public record StockMetrics(LocalDate session, double close, double change, double rsi, double sma20, double sma50, double sma200,
                           double sma200Trend, double averageVolume, double volume, double relativeVolume, double atr,
                           double lossInAtr, boolean homeVolume) {
    /** Sessions of three months, the period the screener's average volume refers to. */
    public static final int VOLUME_SESSIONS = 63;
    public static final int TREND_SESSIONS = 21;
    /** Bars to ask for so every figure is available. */
    public static final int SESSIONS_NEEDED = 260;
    /** Below this number of days with a stated volume no average is formed. */
    private static final int MIN_VOLUME_DAYS = 40;

    /** Distance of the close from an average in percent; NaN without the average. */
    public double distance(double average) {
        return Double.isNaN(average) || average == 0 ? Double.NaN : (close - average) / average * 100;
    }

    /** Empty figures when the series has fewer than two bars. */
    public static StockMetrics of(DailySeries series, IndicatorEngine engine) {
        List<DailyBar> bars = series.bars();
        int last = bars.size() - 1;
        if (last < 1) {
            LocalDate session = bars.isEmpty() ? null : bars.get(0).session();
            double only = bars.isEmpty() ? Double.NaN : bars.get(0).close().doubleValue();
            return new StockMetrics(session, only, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN,
                    Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, series.homeListing());
        }
        List<Candle> candles = new ArrayList<>(bars.size());
        for (DailyBar bar : bars) {
            candles.add(new Candle(bar.session().atTime(12, 0).toInstant(ZoneOffset.UTC), bar.open(), bar.high(), bar.low(), bar.close(),
                    bar.volume() == null ? BigDecimal.ZERO : bar.volume()));
        }
        double close = bars.get(last).close().doubleValue();
        double before = bars.get(last - 1).close().doubleValue();
        double change = before == 0 ? Double.NaN : (close - before) / before * 100;

        double[] sma200 = line(engine, candles, IndicatorType.SMA, 200);
        double trendBase = at(sma200, last - TREND_SESSIONS);
        double trend = Double.isNaN(trendBase) || trendBase == 0 ? Double.NaN : (at(sma200, last) - trendBase) / trendBase * 100;
        double[] atr = line(engine, candles, IndicatorType.ATR, 14);
        double atrBefore = at(atr, last - 1);
        double lossInAtr = Double.isNaN(atrBefore) || atrBefore == 0 ? Double.NaN : (before - close) / atrBefore;

        double sum = 0;
        int days = 0;
        for (DailyBar bar : series.recent(VOLUME_SESSIONS)) {
            if (bar.volume() == null) continue;
            sum += bar.volume().doubleValue();
            days++;
        }
        // A venue that reports no volume at all delivers zeros; that is "unknown", not "illiquid".
        double average = days < MIN_VOLUME_DAYS || sum == 0 ? Double.NaN : sum / days;
        // The day's own volume does not depend on the average; only a venue that never reports any has none.
        double volume = sum == 0 || bars.get(last).volume() == null ? Double.NaN : bars.get(last).volume().doubleValue();
        double relative = Double.isNaN(volume) || Double.isNaN(average) ? Double.NaN : volume / average;
        return new StockMetrics(bars.get(last).session(), close, change, at(line(engine, candles, IndicatorType.RSI, 14), last),
                at(line(engine, candles, IndicatorType.SMA, 20), last), at(line(engine, candles, IndicatorType.SMA, 50), last),
                at(sma200, last), trend, average, volume, relative, at(atr, last), lossInAtr, series.homeListing());
    }

    private static double[] line(IndicatorEngine engine, List<Candle> candles, IndicatorType type, int period) {
        return engine.compute(IndicatorSpec.of(type).with("period", period), candles).line("value")
                .map(line -> line.values()).orElse(new double[0]);
    }

    private static double at(double[] values, int index) {
        return index < 0 || index >= values.length ? Double.NaN : values[index];
    }
}
