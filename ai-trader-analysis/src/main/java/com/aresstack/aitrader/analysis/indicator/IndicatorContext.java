package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.application.fundamentals.FundamentalHistory;
import com.aresstack.aitrader.domain.Candle;

import java.time.ZoneId;
import java.util.List;

/**
 * What an indicator needs beyond the candles it is drawn on.
 *
 * @param dailyCandles daily candles of the same listing reaching back before the first chart
 *                     candle; empty where none were loaded
 * @param zone         the zone in which a candle belongs to a trading day
 * @param fundamentals the fiscal-year figures of the charted security; empty where none are known
 */
public record IndicatorContext(List<Candle> dailyCandles, ZoneId zone, FundamentalHistory fundamentals) {
    public static final IndicatorContext NONE = new IndicatorContext(List.of(), ZoneId.systemDefault());

    public IndicatorContext {
        dailyCandles = dailyCandles == null ? List.of() : List.copyOf(dailyCandles);
        zone = zone == null ? ZoneId.systemDefault() : zone;
        fundamentals = fundamentals == null ? FundamentalHistory.empty() : fundamentals;
    }

    /** Without company figures. */
    public IndicatorContext(List<Candle> dailyCandles, ZoneId zone) {
        this(dailyCandles, zone, null);
    }
}
