package com.aresstack.aitrader.analysis.indicator;

import com.aresstack.aitrader.domain.Candle;

import java.time.ZoneId;
import java.util.List;

/**
 * What an indicator needs beyond the candles it is drawn on.
 *
 * @param dailyCandles daily candles of the same listing reaching back before the first chart
 *                     candle; empty where none were loaded
 * @param zone         the zone in which a candle belongs to a trading day
 */
public record IndicatorContext(List<Candle> dailyCandles, ZoneId zone) {
    public static final IndicatorContext NONE = new IndicatorContext(List.of(), ZoneId.systemDefault());

    public IndicatorContext {
        dailyCandles = dailyCandles == null ? List.of() : List.copyOf(dailyCandles);
        zone = zone == null ? ZoneId.systemDefault() : zone;
    }
}
