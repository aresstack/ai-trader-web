package com.aresstack.aitrader.analysis.live;

import com.aresstack.aitrader.analysis.drawing.TradingTimeAxis;
import com.aresstack.aitrader.domain.AggregationPeriod;
import com.aresstack.aitrader.domain.Candle;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;

/**
 * One candle per interval, like the ProTrader: an interval without a trade gets a flat candle on
 * the previous close with zero volume, so minute candles stand side by side and the index-based
 * time axis keeps its pace. Gaps are only filled between candles of the same local day, never
 * across the night or a weekend, and never for daily candles. Pure, without a toolkit, for tests.
 */
public final class CandleGrid {
    /** Beyond this many fillers in one gap the gap is left alone; a day has 1440 minutes. */
    static final int MAX_FILL = 100_000;

    private CandleGrid() {
    }

    /** A filler: flat on the close, no volume. */
    public static boolean isFiller(Candle candle) {
        return candle.volume().signum() == 0 && candle.open().compareTo(candle.close()) == 0
                && candle.high().compareTo(candle.close()) == 0 && candle.low().compareTo(candle.close()) == 0;
    }

    public static List<Candle> fill(List<Candle> candles, AggregationPeriod period, ZoneId zone) {
        if (candles.size() < 2 || period == null || period == AggregationPeriod.ONE_DAY) return candles;
        Duration length = TradingTimeAxis.duration(period);
        long step = length.toMillis();
        List<Candle> result = new ArrayList<>(candles.size());
        Candle previous = null;
        for (Candle candle : candles) {
            if (previous != null) {
                LocalDate day = previous.time().atZone(zone).toLocalDate();
                long missing = (candle.time().toEpochMilli() - previous.time().toEpochMilli()) / step - 1;
                if (missing > 0 && missing <= MAX_FILL && candle.time().atZone(zone).toLocalDate().equals(day)) {
                    BigDecimal close = previous.close();
                    for (long i = 1; i <= missing; i++) {
                        Instant time = Instant.ofEpochMilli(previous.time().toEpochMilli() + i * step);
                        result.add(new Candle(time, close, close, close, close, BigDecimal.ZERO));
                    }
                }
            }
            result.add(candle);
            previous = candle;
        }
        return result.size() == candles.size() ? candles : List.copyOf(result);
    }
}
